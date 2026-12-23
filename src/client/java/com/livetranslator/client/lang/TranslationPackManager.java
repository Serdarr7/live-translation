package com.livetranslator.client.lang;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.config.TranslatorConfig;
import net.minecraft.SharedConstants;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.pack.PackFormat;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Manages the active translation resource pack on disk inside .minecraft/resourcepacks/<packFolder>
 * and keeps an in-memory map for instant live preview updates.
 */
public final class TranslationPackManager {
	public record DiscoveredPack(
			String packFolder,
			String languageCode,
			String languageName,
			String languageRegion,
			boolean bidirectional
	) {
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final long SAVE_DEBOUNCE_MS = 350L;
	private static final long[] RETRY_BACKOFF_MS = {1_000L, 2_000L, 5_000L, 15_000L, 30_000L};
	private static final Pattern NS_INVALID_CHARS = Pattern.compile("[^a-z0-9_.-]");
	private static final Pattern NS_EDGE_DOTS = Pattern.compile("^\\.+|\\.+$");
	private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

	private final Path gameDirectory;
	private volatile String packFolder;
	private volatile String languageCode;
	private volatile String languageName;
	private volatile String languageRegion;
	private volatile boolean bidirectional;

	private volatile Path packRoot;
	private volatile Path mcmetaPath;
	private volatile Path langFilePath;
	private volatile Path flagsFilePath;
	private volatile Path glossaryFilePath;
	private volatile Path qaIgnoresFilePath;

	private final Map<String, String> translations = new ConcurrentHashMap<>();
	private final Map<String, String> keyNamespaces = new ConcurrentHashMap<>();
	private final Set<String> activeDiskNamespaces = ConcurrentHashMap.newKeySet();
	private final Set<String> removedKeys = ConcurrentHashMap.newKeySet();
	private final Set<String> flaggedKeys = ConcurrentHashMap.newKeySet();
	private final Set<String> ignoredIdenticalKeys = ConcurrentHashMap.newKeySet();
	private final Map<String, String> pinnedGlossary = new ConcurrentHashMap<>();
	private volatile Function<String, String> namespaceResolver = key -> null;
	private volatile boolean previewEnabled = true;

	// Lock ordering: ioLock -> saveLock (saveLock never acquires ioLock)
	private final Object ioLock = new Object();
	private final Object saveLock = new Object();
	private final ScheduledExecutorService saveExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread t = new Thread(r, "livetranslator-io");
		t.setDaemon(true);
		return t;
	});
	private ScheduledFuture<?> pendingSaveFuture;
	private boolean translationsDirty = false;
	private final Set<String> dirtyNamespaces = new TreeSet<>();
	private boolean flagsDirty = false;
	private boolean glossaryDirty = false;
	private boolean qaIgnoresDirty = false;
	private int consecutiveSaveFailures = 0;
	private volatile boolean shutdownRequested = false;

	public TranslationPackManager(Path gameDirectory, TranslatorConfig config) {
		this.gameDirectory = gameDirectory;
		applyConfig(config);
	}

	public void applyConfig(TranslatorConfig config) {
		if (this.packRoot != null) {
			flushPendingSaves();
		}
		synchronized (ioLock) {
			synchronized (saveLock) {
				boolean packOrLangChanged = !Objects.equals(this.packFolder, config.getPackFolder())
						|| !Objects.equals(this.languageCode, config.getLanguageCode());
				this.packFolder = config.getPackFolder();
				this.languageCode = config.getLanguageCode();
				this.languageName = config.getLanguageName();
				this.languageRegion = config.getLanguageRegion();
				this.bidirectional = config.isBidirectional();
				this.packRoot = gameDirectory.resolve("resourcepacks").resolve(this.packFolder);
				this.mcmetaPath = this.packRoot.resolve("pack.mcmeta");
				this.langFilePath = this.packRoot.resolve("assets").resolve("minecraft").resolve("lang").resolve(this.languageCode + ".json");
				this.flagsFilePath = this.packRoot.resolve("flags.json");
				this.glossaryFilePath = this.packRoot.resolve("glossary.json");
				this.qaIgnoresFilePath = this.packRoot.resolve("qa_ignores.json");
				if (packOrLangChanged) {
					this.removedKeys.clear();
					this.keyNamespaces.clear();
					this.activeDiskNamespaces.clear();
					this.dirtyNamespaces.clear();
					this.consecutiveSaveFailures = 0;
				}
			}
		}
	}

	public Path getPackRoot() {
		return packRoot;
	}

	public Path getLangFilePath() {
		return langFilePath;
	}

	public Path getLangFilePath(String namespace) {
		String ns = sanitizeNamespace(namespace);
		return this.packRoot.resolve("assets").resolve(ns).resolve("lang").resolve(this.languageCode + ".json");
	}

	public void setNamespaceResolver(Function<String, String> resolver) {
		this.namespaceResolver = (resolver != null) ? resolver : (key -> null);
	}

	public String getNamespaceForKey(String key) {
		if (key == null || key.isEmpty()) {
			return ReferenceLanguageManager.VANILLA_NAMESPACE;
		}
		String stored = keyNamespaces.get(key);
		if (stored != null && !stored.isEmpty()) {
			return stored;
		}
		String resolved = namespaceResolver.apply(key);
		if (resolved != null && !resolved.isBlank()) {
			return sanitizeNamespace(resolved);
		}
		return ReferenceLanguageManager.VANILLA_NAMESPACE;
	}

	public Set<String> getTranslatedNamespaces() {
		TreeSet<String> result = new TreeSet<>();
		for (String key : translations.keySet()) {
			String ns = keyNamespaces.get(key);
			result.add((ns != null && !ns.isEmpty()) ? ns : ReferenceLanguageManager.VANILLA_NAMESPACE);
		}
		return Collections.unmodifiableSet(result);
	}

	public static String sanitizeNamespace(String raw) {
		if (raw == null || raw.isBlank()) {
			return ReferenceLanguageManager.VANILLA_NAMESPACE;
		}
		String cleaned = NS_INVALID_CHARS.matcher(raw.trim().toLowerCase(Locale.ROOT)).replaceAll("");
		while (cleaned.contains("..")) {
			cleaned = cleaned.replace("..", "");
		}
		cleaned = NS_EDGE_DOTS.matcher(cleaned).replaceAll("");
		return cleaned.isEmpty() ? ReferenceLanguageManager.VANILLA_NAMESPACE : cleaned;
	}

	public Path getGlossaryFilePath() {
		return glossaryFilePath;
	}

	public Path getDefaultExportZipPath() {
		return PackExporter.defaultExportPath(this.packRoot, this.packFolder, this.languageCode);
	}

	/**
	 * Flushes all pending edits and packages a clean, publish-ready release ZIP into
	 * {@code <packRoot>/exports/<Pack-Folder>-<langCode>.zip}.
	 */
	public PackExporter.ExportResult exportReleaseZip() throws IOException {
		return exportReleaseZip(null);
	}

	/**
	 * Flushes all pending edits and packages a clean, publish-ready release ZIP to {@code outputZip}
	 * (or the default {@code exports/} path if {@code outputZip} is null).
	 */
	public PackExporter.ExportResult exportReleaseZip(Path outputZip) throws IOException {
		flushPendingSaves();
		synchronized (ioLock) {
			ensurePackStructureLocked(this.packRoot, this.mcmetaPath, this.langFilePath);
			Path target = (outputZip != null)
					? outputZip
					: PackExporter.defaultExportPath(this.packRoot, this.packFolder, this.languageCode);
			PackExporter.ExportResult result = PackExporter.exportPack(this.packRoot, target);
			LiveTranslatorClient.LOGGER.info("Exported clean release ZIP {} ({} files across {} namespace(s), {} bytes)",
					result.zipPath(), result.fileCount(), result.namespaceCount(), result.sizeBytes());
			return result;
		}
	}

	public String getPackFolder() {
		return packFolder;
	}

	public String getLanguageCode() {
		return languageCode;
	}

	public String getLanguageName() {
		return languageName;
	}

	public String getLanguageRegion() {
		return languageRegion;
	}

	public boolean isBidirectional() {
		return bidirectional;
	}

	public String getDisplayLabel() {
		return languageName + " (" + languageCode + ")";
	}

	public boolean isPreviewEnabled() {
		return previewEnabled;
	}

	public void setPreviewEnabled(boolean enabled) {
		this.previewEnabled = enabled;
		LiveTranslatorClient.TRANSLATION_VERSION.incrementAndGet();
	}

	public void togglePreview() {
		this.previewEnabled = !this.previewEnabled;
		LiveTranslatorClient.TRANSLATION_VERSION.incrementAndGet();
	}

	public void load(boolean createIfMissing) {
		flushPendingSaves();
		synchronized (ioLock) {
			if (createIfMissing) {
				try {
					ensurePackStructure();
				} catch (IOException e) {
					LiveTranslatorClient.LOGGER.error("Failed to create resource pack structure at {}", packRoot, e);
				}
			}

			translations.clear();
			keyNamespaces.clear();
			activeDiskNamespaces.clear();

			int loadedNamespaces = 0;
			if (Files.isRegularFile(langFilePath)) {
				activeDiskNamespaces.add(ReferenceLanguageManager.VANILLA_NAMESPACE);
				if (loadLangFileIntoNamespace(langFilePath, ReferenceLanguageManager.VANILLA_NAMESPACE, true) > 0) {
					loadedNamespaces++;
				}
			}

			Path assetsDir = packRoot.resolve("assets");
			if (Files.isDirectory(assetsDir)) {
				try (Stream<Path> dirs = Files.list(assetsDir)) {
					List<Path> nsDirs = dirs.filter(Files::isDirectory)
							.sorted(Comparator.comparing(p -> p.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
							.toList();
					for (Path nsDir : nsDirs) {
						String dirName = nsDir.getFileName().toString();
						if (ReferenceLanguageManager.VANILLA_NAMESPACE.equals(dirName)) {
							continue;
						}
						if (!dirName.equals(sanitizeNamespace(dirName))) {
							continue;
						}
						Path nsLangFile = nsDir.resolve("lang").resolve(this.languageCode + ".json");
						if (Files.isRegularFile(nsLangFile)) {
							activeDiskNamespaces.add(dirName);
							if (loadLangFileIntoNamespace(nsLangFile, dirName, false) > 0) {
								loadedNamespaces++;
							}
						}
					}
				} catch (IOException e) {
					LiveTranslatorClient.LOGGER.error("Failed to scan namespaces under {}", assetsDir, e);
				}
			}

			removedKeys.removeAll(translations.keySet());
			LiveTranslatorClient.TRANSLATION_VERSION.incrementAndGet();
			loadFlags();
			loadGlossary();
			loadQaIgnores();
			LiveTranslatorClient.LOGGER.info("Loaded {} translations across {} namespace(s) for {} ({} flagged, {} pinned terms) from {}",
					translations.size(), Math.max(1, loadedNamespaces), getDisplayLabel(), flaggedKeys.size(), pinnedGlossary.size(), packRoot);
		}
	}

	private int loadLangFileIntoNamespace(Path file, String namespace, boolean overwriteExisting) {
		int count = 0;
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			JsonElement root = JsonParser.parseReader(reader);
			if (root != null && root.isJsonObject()) {
				JsonObject obj = root.getAsJsonObject();
				for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
					if (entry.getValue().isJsonPrimitive()) {
						String val = entry.getValue().getAsString();
						if (!val.isEmpty()) {
							if (overwriteExisting) {
								translations.put(entry.getKey(), val);
								keyNamespaces.put(entry.getKey(), namespace);
								count++;
							} else if (translations.putIfAbsent(entry.getKey(), val) == null) {
								keyNamespaces.putIfAbsent(entry.getKey(), namespace);
								count++;
							}
						}
					}
				}
			}
		} catch (Exception e) {
			LiveTranslatorClient.LOGGER.error("Failed to load {}", file, e);
		}
		return count;
	}

	private void loadFlags() {
		flaggedKeys.clear();
		if (!Files.isRegularFile(flagsFilePath)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(flagsFilePath, StandardCharsets.UTF_8)) {
			JsonElement root = JsonParser.parseReader(reader);
			if (root != null && root.isJsonArray()) {
				for (JsonElement el : root.getAsJsonArray()) {
					if (el.isJsonPrimitive()) {
						String key = el.getAsString();
						if (!key.isEmpty()) {
							flaggedKeys.add(key);
						}
					}
				}
			}
		} catch (Exception e) {
			LiveTranslatorClient.LOGGER.error("Failed to load {}", flagsFilePath, e);
		}
	}

	public boolean isFlagged(String key) {
		return key != null && flaggedKeys.contains(key);
	}

	public int flaggedCount() {
		return flaggedKeys.size();
	}

	public boolean toggleFlag(String key) {
		if (key == null || key.isEmpty()) {
			return false;
		}
		boolean nowFlagged;
		if (flaggedKeys.contains(key)) {
			flaggedKeys.remove(key);
			nowFlagged = false;
		} else {
			flaggedKeys.add(key);
			nowFlagged = true;
		}
		markFlagsDirtyAndSchedule();
		return nowFlagged;
	}

	private boolean saveFlagsSnapshot(Path targetRoot, Path targetFlags, TreeSet<String> snapshot) {
		try {
			Files.createDirectories(targetRoot);
			JsonArray arr = new JsonArray();
			for (String key : snapshot) {
				arr.add(key);
			}
			writeAtomic(targetFlags, GSON.toJson(arr) + "\n");
			return true;
		} catch (IOException e) {
			LiveTranslatorClient.LOGGER.error("Failed to save {}", targetFlags, e);
			return false;
		}
	}

	private void loadQaIgnores() {
		ignoredIdenticalKeys.clear();
		if (qaIgnoresFilePath == null || !Files.isRegularFile(qaIgnoresFilePath)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(qaIgnoresFilePath, StandardCharsets.UTF_8)) {
			JsonElement root = JsonParser.parseReader(reader);
			if (root != null && root.isJsonArray()) {
				for (JsonElement el : root.getAsJsonArray()) {
					if (el.isJsonPrimitive()) {
						String key = el.getAsString();
						if (!key.isEmpty()) {
							ignoredIdenticalKeys.add(key);
						}
					}
				}
			}
		} catch (Exception e) {
			LiveTranslatorClient.LOGGER.error("Failed to load {}", qaIgnoresFilePath, e);
		}
	}

	public Path getQaIgnoresFilePath() {
		return qaIgnoresFilePath;
	}

	public boolean isSameAsEnIgnored(String key) {
		return key != null && ignoredIdenticalKeys.contains(key);
	}

	public Set<String> getIgnoredIdenticalKeys() {
		return Collections.unmodifiableSet(ignoredIdenticalKeys);
	}

	public boolean toggleSameAsEnIgnored(String key) {
		if (key == null || key.isEmpty()) {
			return false;
		}
		boolean nowIgnored;
		synchronized (saveLock) {
			if (ignoredIdenticalKeys.contains(key)) {
				ignoredIdenticalKeys.remove(key);
				nowIgnored = false;
			} else {
				ignoredIdenticalKeys.add(key);
				nowIgnored = true;
			}
			qaIgnoresDirty = true;
			consecutiveSaveFailures = 0;
			scheduleDebouncedSaveLocked(SAVE_DEBOUNCE_MS);
		}
		return nowIgnored;
	}

	public void setSameAsEnIgnored(String key, boolean ignored) {
		if (key == null || key.isEmpty()) {
			return;
		}
		synchronized (saveLock) {
			boolean changed = ignored ? ignoredIdenticalKeys.add(key) : ignoredIdenticalKeys.remove(key);
			if (changed) {
				qaIgnoresDirty = true;
				consecutiveSaveFailures = 0;
				scheduleDebouncedSaveLocked(SAVE_DEBOUNCE_MS);
			}
		}
	}

	private boolean saveQaIgnoresSnapshot(Path targetRoot, Path targetFile, TreeSet<String> snapshot) {
		try {
			Files.createDirectories(targetRoot);
			JsonArray arr = new JsonArray();
			for (String key : snapshot) {
				arr.add(key);
			}
			writeAtomic(targetFile, GSON.toJson(arr) + "\n");
			return true;
		} catch (IOException e) {
			LiveTranslatorClient.LOGGER.error("Failed to save {}", targetFile, e);
			return false;
		}
	}

	private void loadGlossary() {
		pinnedGlossary.clear();
		if (glossaryFilePath == null || !Files.isRegularFile(glossaryFilePath)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(glossaryFilePath, StandardCharsets.UTF_8)) {
			JsonElement root = JsonParser.parseReader(reader);
			if (root != null && root.isJsonObject()) {
				for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject().entrySet()) {
					if (entry.getValue().isJsonPrimitive()) {
						String src = normalizeSpaces(entry.getKey());
						String dst = normalizeSpaces(entry.getValue().getAsString());
						if (!src.isEmpty() && !dst.isEmpty()) {
							removePinnedIgnoreCaseLocked(src);
							pinnedGlossary.put(src, dst);
						}
					}
				}
			}
		} catch (Exception e) {
			LiveTranslatorClient.LOGGER.error("Failed to load {}", glossaryFilePath, e);
		}
	}

	public Map<String, String> getPinnedTerms() {
		TreeMap<String, String> sorted = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		sorted.putAll(pinnedGlossary);
		return Collections.unmodifiableMap(sorted);
	}

	public int pinnedTermCount() {
		return pinnedGlossary.size();
	}

	public String getPinnedTerm(String source) {
		String clean = normalizeSpaces(source);
		if (clean.isEmpty()) {
			return null;
		}
		String direct = pinnedGlossary.get(clean);
		if (direct != null) {
			return direct;
		}
		for (Map.Entry<String, String> entry : pinnedGlossary.entrySet()) {
			if (entry.getKey().equalsIgnoreCase(clean)) {
				return entry.getValue();
			}
		}
		return null;
	}

	public void setPinnedTerm(String source, String target) {
		String cleanSrc = normalizeSpaces(source);
		String cleanDst = normalizeSpaces(target);
		if (cleanSrc.isEmpty()) {
			return;
		}
		if (cleanDst.isEmpty()) {
			removePinnedTerm(cleanSrc);
			return;
		}
		synchronized (saveLock) {
			removePinnedIgnoreCaseLocked(cleanSrc);
			pinnedGlossary.put(cleanSrc, cleanDst);
			glossaryDirty = true;
			consecutiveSaveFailures = 0;
			scheduleDebouncedSaveLocked(SAVE_DEBOUNCE_MS);
		}
	}

	public boolean removePinnedTerm(String source) {
		String cleanSrc = normalizeSpaces(source);
		if (cleanSrc.isEmpty()) {
			return false;
		}
		synchronized (saveLock) {
			boolean removed = removePinnedIgnoreCaseLocked(cleanSrc);
			if (removed) {
				glossaryDirty = true;
				consecutiveSaveFailures = 0;
				scheduleDebouncedSaveLocked(SAVE_DEBOUNCE_MS);
			}
			return removed;
		}
	}

	private boolean removePinnedIgnoreCaseLocked(String cleanSrc) {
		boolean removed = pinnedGlossary.remove(cleanSrc) != null;
		for (String existing : new ArrayList<>(pinnedGlossary.keySet())) {
			if (existing.equalsIgnoreCase(cleanSrc)) {
				if (pinnedGlossary.remove(existing) != null) {
					removed = true;
				}
			}
		}
		return removed;
	}

	private boolean saveGlossarySnapshot(Path targetRoot, Path targetGlossary, TreeMap<String, String> snapshot) {
		try {
			Files.createDirectories(targetRoot);
			JsonObject obj = new JsonObject();
			for (Map.Entry<String, String> entry : snapshot.entrySet()) {
				obj.addProperty(entry.getKey(), entry.getValue());
			}
			writeAtomic(targetGlossary, GSON.toJson(obj) + "\n");
			return true;
		} catch (IOException e) {
			LiveTranslatorClient.LOGGER.error("Failed to save {}", targetGlossary, e);
			return false;
		}
	}

	private static String normalizeSpaces(String text) {
		return text == null ? "" : MULTI_SPACE.matcher(text.trim()).replaceAll(" ");
	}

	public void ensurePackStructure() throws IOException {
		synchronized (ioLock) {
			ensurePackStructureLocked(this.packRoot, this.mcmetaPath, this.langFilePath);
		}
	}

	private void ensurePackStructureLocked(Path targetRoot, Path targetMcmeta, Path targetLangFile) throws IOException {
		Files.createDirectories(targetLangFile.getParent());
		if (!Files.exists(targetMcmeta)) {
			updateMcmetaLocked(targetRoot, targetMcmeta);
		}
		if (!Files.exists(targetLangFile)) {
			writeAtomic(targetLangFile, "{}\n");
		}
	}

	public void writeMcmeta() throws IOException {
		updateMcmeta();
	}

	/**
	 * Creates or updates pack.mcmeta so the active target language metadata (name, region, bidirectional)
	 * stays in sync while cleanly preserving any other existing fields or languages.
	 */
	public void updateMcmeta() throws IOException {
		synchronized (ioLock) {
			updateMcmetaLocked(this.packRoot, this.mcmetaPath);
		}
	}

	public String getDefaultPackDescription() {
		return languageName + " (" + languageCode + ") translation pack";
	}

	/**
	 * Reads {@code pack.description} from this pack's {@code pack.mcmeta}, falling back to the default description.
	 */
	public String readPackDescription() {
		synchronized (ioLock) {
			return readPackDescription(this.packRoot, getDefaultPackDescription());
		}
	}

	/**
	 * Updates {@code pack.description} inside this pack's {@code pack.mcmeta}, preserving all other fields.
	 */
	public void setPackDescription(String description) throws IOException {
		synchronized (ioLock) {
			ensurePackStructureLocked(this.packRoot, this.mcmetaPath, this.langFilePath);
			String clean = (description == null || description.isBlank()) ? getDefaultPackDescription() : description.trim();
			writePackDescriptionUnchecked(this.packRoot, clean);
		}
	}

	public static String readPackDescription(Path packRoot, String fallback) {
		if (packRoot != null) {
			Path mcmeta = packRoot.resolve("pack.mcmeta");
			if (Files.isRegularFile(mcmeta)) {
				try (Reader reader = Files.newBufferedReader(mcmeta, StandardCharsets.UTF_8)) {
					JsonElement parsed = JsonParser.parseReader(reader);
					if (parsed != null && parsed.isJsonObject()) {
						JsonObject pack = parsed.getAsJsonObject().getAsJsonObject("pack");
						if (pack != null && pack.has("description") && pack.get("description").isJsonPrimitive()) {
							String desc = pack.get("description").getAsString().trim();
							if (!desc.isEmpty()) {
								return desc;
							}
						}
					}
				} catch (Exception ignored) {
				}
			}
		}
		return (fallback != null && !fallback.isBlank()) ? fallback : "Custom translation pack";
	}

	public static void writePackDescription(Path packRoot, String description) throws IOException {
		if (packRoot == null) {
			throw new IOException("Pack directory must not be null");
		}
		writePackDescriptionUnchecked(packRoot, description);
	}

	private static void writePackDescriptionUnchecked(Path packRoot, String description) throws IOException {
		Path mcmeta = packRoot.resolve("pack.mcmeta");
		if (!Files.isRegularFile(mcmeta)) {
			throw new IOException("pack.mcmeta is missing in " + packRoot);
		}
		JsonObject root;
		try (Reader reader = Files.newBufferedReader(mcmeta, StandardCharsets.UTF_8)) {
			JsonElement parsed = JsonParser.parseReader(reader);
			if (parsed == null || !parsed.isJsonObject()) {
				throw new IOException("pack.mcmeta is not a valid JSON object");
			}
			root = parsed.getAsJsonObject();
		}
		JsonObject pack = (root.has("pack") && root.get("pack").isJsonObject())
				? root.getAsJsonObject("pack")
				: new JsonObject();
		String clean = (description == null || description.isBlank()) ? "Custom translation pack" : description.trim();
		pack.addProperty("description", clean);
		root.add("pack", pack);
		writeAtomic(mcmeta, GSON.toJson(root) + "\n");
	}

	private void updateMcmetaLocked(Path targetRoot, Path targetMcmeta) throws IOException {
		Files.createDirectories(targetRoot);
		JsonObject root = null;
		if (Files.isRegularFile(targetMcmeta)) {
			try (Reader reader = Files.newBufferedReader(targetMcmeta, StandardCharsets.UTF_8)) {
				JsonElement parsed = JsonParser.parseReader(reader);
				if (parsed != null && parsed.isJsonObject()) {
					root = parsed.getAsJsonObject();
				}
			} catch (Exception e) {
				LiveTranslatorClient.LOGGER.warn("Existing {} could not be parsed; recreating cleanly", targetMcmeta, e);
			}
		}
		if (root == null) {
			root = new JsonObject();
		}

		int[] packFmt = detectResourcePackFormat();
		int fmtMajor = packFmt[0];
		int fmtMinor = packFmt[1];

		JsonObject pack = (root.has("pack") && root.get("pack").isJsonObject())
				? root.getAsJsonObject("pack")
				: new JsonObject();
		int existingPackFmt = (pack.has("pack_format") && pack.get("pack_format").isJsonPrimitive())
				? safeGetInt(pack.get("pack_format"), -1) : -1;
		if (existingPackFmt < fmtMajor) {
			pack.addProperty("pack_format", fmtMajor);
		}
		if (!pack.has("min_format")) {
			JsonArray minFmt = new JsonArray();
			minFmt.add(fmtMajor);
			minFmt.add(0);
			pack.add("min_format", minFmt);
		}
		int desiredMaxMinor = Math.max(fmtMinor, 1);
		if (!pack.has("max_format") || isFormatTupleOlder(pack.get("max_format"), fmtMajor, fmtMinor)) {
			JsonArray maxFmt = new JsonArray();
			maxFmt.add(fmtMajor);
			maxFmt.add(desiredMaxMinor);
			pack.add("max_format", maxFmt);
		}
		if (!pack.has("description")) {
			pack.addProperty("description", languageName + " (" + languageCode + ") translation pack");
		}
		root.add("pack", pack);

		JsonObject languages = (root.has("language") && root.get("language").isJsonObject())
				? root.getAsJsonObject("language")
				: new JsonObject();
		JsonObject langObj = (languages.has(languageCode) && languages.get(languageCode).isJsonObject())
				? languages.getAsJsonObject(languageCode)
				: new JsonObject();
		langObj.addProperty("name", languageName);
		langObj.addProperty("region", languageRegion);
		langObj.addProperty("bidirectional", bidirectional);
		languages.add(languageCode, langObj);
		root.add("language", languages);

		writeAtomic(targetMcmeta, GSON.toJson(root) + "\n");
	}

	private static int safeGetInt(JsonElement el, int fallback) {
		try {
			return el != null && el.isJsonPrimitive() ? el.getAsInt() : fallback;
		} catch (Exception ignored) {
			return fallback;
		}
	}

	private static boolean isFormatTupleOlder(JsonElement el, int targetMajor, int targetMinor) {
		if (el == null) {
			return true;
		}
		if (el.isJsonPrimitive()) {
			return safeGetInt(el, -1) < targetMajor;
		}
		if (el.isJsonArray()) {
			JsonArray arr = el.getAsJsonArray();
			if (arr.isEmpty()) {
				return true;
			}
			int maj = safeGetInt(arr.get(0), -1);
			int min = arr.size() > 1 ? safeGetInt(arr.get(1), 0) : 0;
			return maj < targetMajor || (maj == targetMajor && min < targetMinor);
		}
		return false;
	}

	public static int[] detectResourcePackFormat() {
		try {
			PackFormat fmt = SharedConstants.getCurrentVersion().packVersion(PackType.CLIENT_RESOURCES);
			return new int[]{fmt.major(), fmt.minor()};
		} catch (Throwable ignored) {
			return new int[]{SharedConstants.RESOURCE_PACK_FORMAT_MAJOR, SharedConstants.RESOURCE_PACK_FORMAT_MINOR};
		}
	}

	public String get(String key) {
		return translations.get(key);
	}

	public boolean has(String key) {
		String val = translations.get(key);
		return val != null && !val.isEmpty();
	}

	public boolean isRemoved(String key) {
		return key != null && removedKeys.contains(key);
	}

	public Map<String, String> all() {
		return Collections.unmodifiableMap(translations);
	}

	public int size() {
		return translations.size();
	}

	public void set(String key, String value) {
		if (key == null || key.isEmpty()) {
			return;
		}
		if (value == null || value.isEmpty()) {
			remove(key);
			return;
		}
		String resolved = namespaceResolver.apply(key);
		String targetNs = (resolved != null && !resolved.isBlank())
				? sanitizeNamespace(resolved)
				: keyNamespaces.getOrDefault(key, ReferenceLanguageManager.VANILLA_NAMESPACE);
		set(key, value, targetNs);
	}

	public void set(String key, String value, String explicitNamespace) {
		if (key == null || key.isEmpty()) {
			return;
		}
		if (value == null || value.isEmpty()) {
			remove(key);
			return;
		}
		String ns = sanitizeNamespace(explicitNamespace);
		synchronized (saveLock) {
			String prevNs = keyNamespaces.put(key, ns);
			if (prevNs != null && !prevNs.equals(ns)) {
				activeDiskNamespaces.add(prevNs);
				dirtyNamespaces.add(prevNs);
			}
			removedKeys.remove(key);
			translations.put(key, value);
			dirtyNamespaces.add(ns);
			translationsDirty = true;
			consecutiveSaveFailures = 0;
			scheduleDebouncedSaveLocked(SAVE_DEBOUNCE_MS);
		}
		LiveTranslatorClient.TRANSLATION_VERSION.incrementAndGet();
	}

	public void remove(String key) {
		if (key == null || key.isEmpty()) {
			return;
		}
		boolean existed;
		boolean newlyHidden;
		synchronized (saveLock) {
			String prevNs = keyNamespaces.get(key);
			existed = translations.remove(key) != null;
			newlyHidden = removedKeys.add(key);
			if (existed) {
				String affectedNs = (prevNs != null && !prevNs.isEmpty())
						? prevNs
						: ReferenceLanguageManager.VANILLA_NAMESPACE;
				activeDiskNamespaces.add(affectedNs);
				dirtyNamespaces.add(affectedNs);
				translationsDirty = true;
				consecutiveSaveFailures = 0;
				scheduleDebouncedSaveLocked(SAVE_DEBOUNCE_MS);
			}
		}
		if (existed || newlyHidden) {
			LiveTranslatorClient.TRANSLATION_VERSION.incrementAndGet();
		}
	}

	public void saveAsync() {
		markTranslationsDirtyAndSchedule();
	}

	public void saveSync() {
		synchronized (saveLock) {
			markAllNamespacesDirtyLocked();
			translationsDirty = true;
			consecutiveSaveFailures = 0;
		}
		flushPendingSaves();
	}

	private void markAllNamespacesDirtyLocked() {
		dirtyNamespaces.add(ReferenceLanguageManager.VANILLA_NAMESPACE);
		dirtyNamespaces.addAll(activeDiskNamespaces);
		for (String ns : keyNamespaces.values()) {
			dirtyNamespaces.add(sanitizeNamespace(ns));
		}
	}

	private void markTranslationsDirtyAndSchedule() {
		synchronized (saveLock) {
			markAllNamespacesDirtyLocked();
			translationsDirty = true;
			consecutiveSaveFailures = 0;
			scheduleDebouncedSaveLocked(SAVE_DEBOUNCE_MS);
		}
	}

	private void markFlagsDirtyAndSchedule() {
		synchronized (saveLock) {
			flagsDirty = true;
			consecutiveSaveFailures = 0;
			scheduleDebouncedSaveLocked(SAVE_DEBOUNCE_MS);
		}
	}

	private void scheduleDebouncedSaveLocked(long delayMs) {
		if (shutdownRequested) {
			return;
		}
		if (pendingSaveFuture != null && !pendingSaveFuture.isDone()) {
			pendingSaveFuture.cancel(false);
		}
		pendingSaveFuture = saveExecutor.schedule(this::flushPendingSaves, delayMs, TimeUnit.MILLISECONDS);
	}

	int getConsecutiveSaveFailures() {
		synchronized (saveLock) {
			return consecutiveSaveFailures;
		}
	}

	boolean hasPendingSaveScheduled() {
		synchronized (saveLock) {
			return pendingSaveFuture != null && !pendingSaveFuture.isDone();
		}
	}

	/**
	 * Synchronously writes any pending debounced translation, flag, or glossary changes to disk in order.
	 */
	public void flushPendingSaves() {
		synchronized (ioLock) {
			Map<String, TreeMap<String, String>> nsSnapshots = null;
			TreeSet<String> targetNamespacesSnapshot = null;
			TreeSet<String> flagsSnapshot = null;
			TreeMap<String, String> glossarySnapshot = null;
			TreeSet<String> qaIgnoresSnapshot = null;
			Path targetRoot;
			Path targetMcmeta;
			String targetLangCode;
			Path targetLang;
			Path targetFlags;
			Path targetGlossary;
			Path targetQaIgnores;
			synchronized (saveLock) {
				if (pendingSaveFuture != null) {
					pendingSaveFuture.cancel(false);
					pendingSaveFuture = null;
				}
				if (!translationsDirty && !flagsDirty && !glossaryDirty && !qaIgnoresDirty) {
					return;
				}
				targetRoot = this.packRoot;
				targetMcmeta = this.mcmetaPath;
				targetLangCode = this.languageCode;
				targetLang = this.langFilePath;
				targetFlags = this.flagsFilePath;
				targetGlossary = this.glossaryFilePath;
				targetQaIgnores = this.qaIgnoresFilePath;
				if (translationsDirty) {
					if (dirtyNamespaces.isEmpty()) {
						markAllNamespacesDirtyLocked();
					}
					targetNamespacesSnapshot = new TreeSet<>(dirtyNamespaces);
					dirtyNamespaces.clear();
					nsSnapshots = new TreeMap<>();
					for (Map.Entry<String, String> entry : translations.entrySet()) {
						String ns = sanitizeNamespace(keyNamespaces.get(entry.getKey()));
						if (targetNamespacesSnapshot.contains(ns)) {
							nsSnapshots.computeIfAbsent(ns, ignored -> new TreeMap<>()).put(entry.getKey(), entry.getValue());
						}
					}
					translationsDirty = false;
				}
				if (flagsDirty) {
					flagsSnapshot = new TreeSet<>(flaggedKeys);
					flagsDirty = false;
				}
				if (glossaryDirty) {
					glossarySnapshot = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
					glossarySnapshot.putAll(pinnedGlossary);
					glossaryDirty = false;
				}
				if (qaIgnoresDirty) {
					qaIgnoresSnapshot = new TreeSet<>(ignoredIdenticalKeys);
					qaIgnoresDirty = false;
				}
			}
			Set<String> failedNamespaces = Collections.emptySet();
			boolean failedFlags = false;
			boolean failedGlossary = false;
			boolean failedQaIgnores = false;
			if (nsSnapshots != null) {
				failedNamespaces = saveNamespaceSnapshotsLocked(
						targetRoot, targetMcmeta, targetLangCode, targetLang, nsSnapshots, targetNamespacesSnapshot);
			}
			if (flagsSnapshot != null) {
				failedFlags = !saveFlagsSnapshot(targetRoot, targetFlags, flagsSnapshot);
			}
			if (glossarySnapshot != null) {
				failedGlossary = !saveGlossarySnapshot(targetRoot, targetGlossary, glossarySnapshot);
			}
			if (qaIgnoresSnapshot != null) {
				failedQaIgnores = !saveQaIgnoresSnapshot(targetRoot, targetQaIgnores, qaIgnoresSnapshot);
			}
			boolean failedTranslations = !failedNamespaces.isEmpty();
			if (failedTranslations || failedFlags || failedGlossary || failedQaIgnores) {
				boolean reachedCap = false;
				int failures;
				synchronized (saveLock) {
					if (failedTranslations) {
						dirtyNamespaces.addAll(failedNamespaces);
						translationsDirty = true;
					}
					if (failedFlags) {
						flagsDirty = true;
					}
					if (failedGlossary) {
						glossaryDirty = true;
					}
					if (failedQaIgnores) {
						qaIgnoresDirty = true;
					}
					failures = ++consecutiveSaveFailures;
					if (failures <= RETRY_BACKOFF_MS.length) {
						scheduleDebouncedSaveLocked(RETRY_BACKOFF_MS[failures - 1]);
					} else {
						reachedCap = true;
					}
				}
				if (reachedCap) {
					LiveTranslatorClient.LOGGER.warn(
							"Pausing automatic save retries after {} consecutive failures for {}; pending edits stay in memory and will retry on next change",
							failures, targetRoot);
				}
			} else {
				synchronized (saveLock) {
					consecutiveSaveFailures = 0;
				}
			}
		}
	}

	public void shutdown() {
		shutdownRequested = true;
		flushPendingSaves();
		saveExecutor.shutdown();
		try {
			saveExecutor.awaitTermination(3, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private Set<String> saveNamespaceSnapshotsLocked(Path targetRoot,
													 Path targetMcmeta,
													 String targetLangCode,
													 Path targetVanillaLangFile,
													 Map<String, TreeMap<String, String>> nsSnapshots,
													 TreeSet<String> targetNamespacesSnapshot) {
		TreeSet<String> toWrite = new TreeSet<>();
		if (targetNamespacesSnapshot != null) {
			toWrite.addAll(targetNamespacesSnapshot);
		}
		toWrite.addAll(nsSnapshots.keySet());
		if (toWrite.isEmpty()) {
			return Collections.emptySet();
		}

		try {
			ensurePackStructureLocked(targetRoot, targetMcmeta, targetVanillaLangFile);
		} catch (IOException e) {
			LiveTranslatorClient.LOGGER.error("Failed to ensure pack structure at {}", targetRoot, e);
			return toWrite;
		}

		Set<String> failed = new TreeSet<>();
		for (String ns : toWrite) {
			TreeMap<String, String> entries = nsSnapshots.get(ns);
			Path nsLangFile = targetRoot.resolve("assets").resolve(ns).resolve("lang").resolve(targetLangCode + ".json");
			boolean isVanilla = ReferenceLanguageManager.VANILLA_NAMESPACE.equals(ns);
			if (isVanilla) {
				if (writeLangJson(nsLangFile, entries != null ? entries : Collections.emptyMap())) {
					activeDiskNamespaces.add(ns);
				} else {
					failed.add(ns);
				}
			} else if (entries != null && !entries.isEmpty()) {
				try {
					Files.createDirectories(nsLangFile.getParent());
					if (writeLangJson(nsLangFile, entries)) {
						activeDiskNamespaces.add(ns);
					} else {
						failed.add(ns);
					}
				} catch (IOException e) {
					LiveTranslatorClient.LOGGER.error("Failed to save {}", nsLangFile, e);
					failed.add(ns);
				}
			} else {
				try {
					Files.deleteIfExists(nsLangFile);
					deleteIfEmptyDir(nsLangFile.getParent());
					if (nsLangFile.getParent() != null) {
						deleteIfEmptyDir(nsLangFile.getParent().getParent());
					}
					activeDiskNamespaces.remove(ns);
				} catch (IOException e) {
					LiveTranslatorClient.LOGGER.error("Failed to clean empty namespace lang file {}", nsLangFile, e);
					failed.add(ns);
				}
			}
		}
		return failed;
	}

	private boolean writeLangJson(Path targetLangFile, Map<String, String> entries) {
		try {
			JsonObject obj = new JsonObject();
			for (Map.Entry<String, String> entry : entries.entrySet()) {
				obj.addProperty(entry.getKey(), entry.getValue());
			}
			writeAtomic(targetLangFile, GSON.toJson(obj) + "\n");
			return true;
		} catch (IOException e) {
			LiveTranslatorClient.LOGGER.error("Failed to save {}", targetLangFile, e);
			return false;
		}
	}

	private static void deleteIfEmptyDir(Path dir) {
		if (dir == null || !Files.isDirectory(dir)) {
			return;
		}
		try (Stream<Path> s = Files.list(dir)) {
			if (s.findAny().isEmpty()) {
				Files.deleteIfExists(dir);
			}
		} catch (IOException ignored) {
		}
	}

	/**
	 * Scans resourcepacks/ for existing unpacked resource packs that declare a language entry in pack.mcmeta.
	 */
	public static List<DiscoveredPack> discoverExistingPacks(Path gameDirectory) {
		List<DiscoveredPack> found = new ArrayList<>();
		Path packsDir = gameDirectory.resolve("resourcepacks");
		if (!Files.isDirectory(packsDir)) {
			return found;
		}
		try (Stream<Path> dirs = Files.list(packsDir)) {
			List<Path> subdirs = dirs.filter(Files::isDirectory).toList();
			for (Path dir : subdirs) {
				Path mcmeta = dir.resolve("pack.mcmeta");
				if (!Files.isRegularFile(mcmeta)) {
					continue;
				}
				try (Reader reader = Files.newBufferedReader(mcmeta, StandardCharsets.UTF_8)) {
					JsonElement root = JsonParser.parseReader(reader);
					if (root == null || !root.isJsonObject()) {
						continue;
					}
					JsonObject langSection = root.getAsJsonObject().getAsJsonObject("language");
					if (langSection == null || langSection.isEmpty()) {
						continue;
					}
					String folderName = dir.getFileName().toString();
					for (Map.Entry<String, JsonElement> entry : langSection.entrySet()) {
						if (!entry.getValue().isJsonObject()) {
							continue;
						}
						JsonObject meta = entry.getValue().getAsJsonObject();
						String code = TranslatorConfig.sanitizeLangCode(entry.getKey());
						String name = meta.has("name") && meta.get("name").isJsonPrimitive()
								? meta.get("name").getAsString() : code;
						String region = meta.has("region") && meta.get("region").isJsonPrimitive()
								? meta.get("region").getAsString() : code;
						boolean bidi = meta.has("bidirectional") && meta.get("bidirectional").isJsonPrimitive()
								&& meta.get("bidirectional").getAsBoolean();
						found.add(new DiscoveredPack(folderName, code, name, region, bidi));
					}
				} catch (Exception ignored) {
				}
			}
		} catch (IOException ignored) {
		}
		found.sort(Comparator.comparing(DiscoveredPack::packFolder, String.CASE_INSENSITIVE_ORDER));
		return found;
	}

	private static void writeAtomic(Path target, String content) throws IOException {
		Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
		try {
			try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
				writer.write(content);
			}
			try {
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException | RuntimeException e) {
			try {
				Files.deleteIfExists(tmp);
			} catch (IOException ignored) {
			}
			throw e;
		}
	}
}
