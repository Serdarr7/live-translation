package com.livetranslator.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.livetranslator.client.LiveTranslatorClient;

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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Persistent client configuration stored in config/livetranslator.json.
 */
public final class TranslatorConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final Pattern INVALID_LANG_CHARS = Pattern.compile("[^a-z0-9_]");
	private static final Pattern CONTROL_CHARS = Pattern.compile("[\\u0000-\\u001F\\u007F]");
	private static final Pattern INVALID_FILENAME_CHARS = Pattern.compile("[<>:\"|?*]");
	private static final Pattern EDGE_DOTS_AND_SPACES = Pattern.compile("^[.\\s]+|[.\\s]+$");

	private final Path configPath;

	private String packFolder = "Custom-Translation";
	private String languageCode = "custom_lang";
	private String languageName = "Custom Language";
	private String languageRegion = "Custom";
	private boolean bidirectional = false;
	private List<String> referenceLanguages = new ArrayList<>();
	private final Map<String, List<String>> projectReferenceLanguages = new LinkedHashMap<>();
	private final Map<String, String> projectExportNames = new LinkedHashMap<>();
	private boolean showOriginalScript = false;
	private boolean configured = false;

	public TranslatorConfig(Path gameDirectory) {
		this.configPath = gameDirectory.resolve("config").resolve(LiveTranslatorClient.MOD_ID + ".json");
	}

	public Path getConfigPath() {
		return configPath;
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

	public List<String> getReferenceLanguages() {
		return Collections.unmodifiableList(referenceLanguages);
	}

	public static String projectKey(String packFolder, String languageCode) {
		return sanitizeFolderName(packFolder) + "/" + sanitizeLangCode(languageCode);
	}

	/**
	 * Returns the saved reference languages for a specific (packFolder, languageCode) project,
	 * or null if that project has no saved reference list yet.
	 */
	public List<String> getProjectReferenceLanguages(String packFolder, String languageCode) {
		String key = projectKey(packFolder, languageCode);
		List<String> refs = projectReferenceLanguages.get(key);
		return refs != null ? Collections.unmodifiableList(refs) : null;
	}

	/**
	 * Returns the saved export ZIP pack name for a specific project, or null if not customized yet.
	 */
	public String getProjectExportName(String packFolder, String languageCode) {
		return projectExportNames.get(projectKey(packFolder, languageCode));
	}

	/**
	 * Persists a custom export ZIP pack name for a specific project (empty clears the override).
	 */
	public void setProjectExportName(String packFolder, String languageCode, String exportName) {
		String key = projectKey(packFolder, languageCode);
		String cleaned = exportName == null ? "" : exportName.trim();
		if (cleaned.isEmpty()) {
			if (projectExportNames.remove(key) != null) {
				save();
			}
			return;
		}
		if (!cleaned.equals(projectExportNames.get(key))) {
			projectExportNames.put(key, cleaned);
			save();
		}
	}

	public boolean isShowOriginalScript() {
		return showOriginalScript;
	}

	public boolean isConfigured() {
		return configured;
	}

	public void setShowOriginalScript(boolean showOriginalScript) {
		this.showOriginalScript = showOriginalScript;
		save();
	}

	public void updateProject(String packFolder, String languageCode, String languageName,
							  String languageRegion, boolean bidirectional, List<String> referenceLanguages) {
		this.packFolder = sanitizeFolderName(packFolder);
		this.languageCode = sanitizeLangCode(languageCode);
		this.languageName = (languageName == null || languageName.isBlank()) ? this.languageCode : languageName.trim();
		this.languageRegion = (languageRegion == null || languageRegion.isBlank()) ? this.languageCode : languageRegion.trim();
		this.bidirectional = bidirectional;
		setReferenceLanguagesInternal(referenceLanguages);
		this.projectReferenceLanguages.put(projectKey(this.packFolder, this.languageCode), new ArrayList<>(this.referenceLanguages));
		this.configured = true;
		save();
	}

	public boolean ensureDefaultReferenceLanguage(String gameSelectedLanguage) {
		if (!this.referenceLanguages.isEmpty()) {
			return false;
		}
		String preferred = sanitizeLangCodeOrNull(gameSelectedLanguage);
		if (preferred != null && !preferred.equals(this.languageCode)) {
			this.referenceLanguages.add(preferred);
		} else {
			this.referenceLanguages.add("en_us");
		}
		return true;
	}

	private void setReferenceLanguagesInternal(List<String> codes) {
		Set<String> deduped = new LinkedHashSet<>();
		if (codes != null) {
			for (String code : codes) {
				String clean = sanitizeLangCodeOrNull(code);
				if (clean != null) {
					deduped.add(clean);
				}
			}
		}
		if (deduped.isEmpty()) {
			deduped.add("en_us");
		}
		this.referenceLanguages = new ArrayList<>(deduped);
	}

	public void load() {
		if (!Files.isRegularFile(configPath)) {
			this.configured = false;
			return;
		}
		try (Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
			JsonElement root = JsonParser.parseReader(reader);
			if (root == null || !root.isJsonObject()) {
				return;
			}
			JsonObject obj = root.getAsJsonObject();
			if (obj.has("packFolder") && obj.get("packFolder").isJsonPrimitive()) {
				this.packFolder = sanitizeFolderName(obj.get("packFolder").getAsString());
			}
			if (obj.has("languageCode") && obj.get("languageCode").isJsonPrimitive()) {
				this.languageCode = sanitizeLangCode(obj.get("languageCode").getAsString());
			}
			if (obj.has("languageName") && obj.get("languageName").isJsonPrimitive()) {
				String name = obj.get("languageName").getAsString().trim();
				if (!name.isEmpty()) {
					this.languageName = name;
				}
			}
			if (obj.has("languageRegion") && obj.get("languageRegion").isJsonPrimitive()) {
				String region = obj.get("languageRegion").getAsString().trim();
				if (!region.isEmpty()) {
					this.languageRegion = region;
				}
			}
			if (obj.has("bidirectional") && obj.get("bidirectional").isJsonPrimitive()) {
				this.bidirectional = obj.get("bidirectional").getAsBoolean();
			}
			if (obj.has("showOriginalScript") && obj.get("showOriginalScript").isJsonPrimitive()) {
				this.showOriginalScript = obj.get("showOriginalScript").getAsBoolean();
			}
			if (obj.has("configured") && obj.get("configured").isJsonPrimitive()) {
				this.configured = obj.get("configured").getAsBoolean();
			} else {
				this.configured = true;
			}
			if (obj.has("referenceLanguages") && obj.get("referenceLanguages").isJsonArray()) {
				List<String> loaded = new ArrayList<>();
				for (JsonElement el : obj.getAsJsonArray("referenceLanguages")) {
					if (el.isJsonPrimitive()) {
						String clean = sanitizeLangCodeOrNull(el.getAsString());
						if (clean != null) {
							loaded.add(clean);
						}
					}
				}
				if (!loaded.isEmpty()) {
					this.referenceLanguages = new ArrayList<>(new LinkedHashSet<>(loaded));
				}
			}
			this.projectReferenceLanguages.clear();
			if (obj.has("projectReferenceLanguages") && obj.get("projectReferenceLanguages").isJsonObject()) {
				JsonObject projMap = obj.getAsJsonObject("projectReferenceLanguages");
				for (Map.Entry<String, JsonElement> entry : projMap.entrySet()) {
					if (!entry.getValue().isJsonArray()) {
						continue;
					}
					List<String> loaded = new ArrayList<>();
					for (JsonElement el : entry.getValue().getAsJsonArray()) {
						if (el.isJsonPrimitive()) {
							String clean = sanitizeLangCodeOrNull(el.getAsString());
							if (clean != null) {
								loaded.add(clean);
							}
						}
					}
					if (!loaded.isEmpty()) {
						this.projectReferenceLanguages.put(entry.getKey(), new ArrayList<>(new LinkedHashSet<>(loaded)));
					}
				}
			}
			if (this.configured && !this.referenceLanguages.isEmpty()) {
				String activeKey = projectKey(this.packFolder, this.languageCode);
				this.projectReferenceLanguages.putIfAbsent(activeKey, new ArrayList<>(this.referenceLanguages));
			}
			this.projectExportNames.clear();
			if (obj.has("projectExportNames") && obj.get("projectExportNames").isJsonObject()) {
				JsonObject nameMap = obj.getAsJsonObject("projectExportNames");
				for (Map.Entry<String, JsonElement> entry : nameMap.entrySet()) {
					if (entry.getValue().isJsonPrimitive()) {
						String val = entry.getValue().getAsString().trim();
						if (!val.isEmpty()) {
							this.projectExportNames.put(entry.getKey(), val);
						}
					}
				}
			}
		} catch (Exception e) {
			LiveTranslatorClient.LOGGER.error("Failed to load config from {}", configPath, e);
		}
	}

	public synchronized void save() {
		try {
			Files.createDirectories(configPath.getParent());
			JsonObject obj = new JsonObject();
			obj.addProperty("packFolder", packFolder);
			obj.addProperty("languageCode", languageCode);
			obj.addProperty("languageName", languageName);
			obj.addProperty("languageRegion", languageRegion);
			obj.addProperty("bidirectional", bidirectional);
			JsonArray refs = new JsonArray();
			for (String code : referenceLanguages) {
				refs.add(code);
			}
			obj.add("referenceLanguages", refs);
			if (!projectReferenceLanguages.isEmpty()) {
				JsonObject projObj = new JsonObject();
				for (Map.Entry<String, List<String>> entry : projectReferenceLanguages.entrySet()) {
					JsonArray arr = new JsonArray();
					for (String code : entry.getValue()) {
						arr.add(code);
					}
					projObj.add(entry.getKey(), arr);
				}
				obj.add("projectReferenceLanguages", projObj);
			}
			if (!projectExportNames.isEmpty()) {
				JsonObject exportObj = new JsonObject();
				for (Map.Entry<String, String> entry : projectExportNames.entrySet()) {
					exportObj.addProperty(entry.getKey(), entry.getValue());
				}
				obj.add("projectExportNames", exportObj);
			}
			obj.addProperty("showOriginalScript", showOriginalScript);
			obj.addProperty("configured", configured);
			writeAtomic(configPath, GSON.toJson(obj) + "\n");
		} catch (IOException e) {
			LiveTranslatorClient.LOGGER.error("Failed to save config to {}", configPath, e);
		}
	}

	public static String sanitizeLangCode(String raw) {
		String clean = sanitizeLangCodeOrNull(raw);
		return clean != null ? clean : "custom_lang";
	}

	public static String sanitizeLangCodeOrNull(String raw) {
		if (raw == null) {
			return null;
		}
		String cleaned = INVALID_LANG_CHARS.matcher(raw.trim().toLowerCase(Locale.ROOT).replace('-', '_')).replaceAll("");
		return cleaned.isEmpty() ? null : cleaned;
	}

	private static final Set<String> WINDOWS_RESERVED_NAMES = Set.of(
			"CON", "PRN", "AUX", "NUL",
			"COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
			"LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
	);

	public static String sanitizeFolderName(String raw) {
		return sanitizeSafeFileName(raw, "Custom-Translation");
	}

	public static String sanitizeSafeFileName(String raw, String fallback) {
		String safeFallback = (fallback == null || fallback.isBlank()) ? "Custom-Translation" : fallback;
		if (raw == null) {
			return safeFallback;
		}
		String cleaned = CONTROL_CHARS.matcher(raw.trim()).replaceAll("")
				.replace("\\", "")
				.replace("/", "");
		cleaned = INVALID_FILENAME_CHARS.matcher(cleaned).replaceAll("");
		while (cleaned.contains("..")) {
			cleaned = cleaned.replace("..", "");
		}
		// Strip leading/trailing dots and whitespace (Windows disallows trailing dots, and "." means current dir)
		cleaned = EDGE_DOTS_AND_SPACES.matcher(cleaned).replaceAll("");
		if (cleaned.isEmpty()) {
			return safeFallback;
		}
		int dotIdx = cleaned.indexOf('.');
		String baseUpper = (dotIdx >= 0 ? cleaned.substring(0, dotIdx) : cleaned).toUpperCase(Locale.ROOT);
		if (WINDOWS_RESERVED_NAMES.contains(baseUpper)) {
			cleaned = "_" + cleaned;
		}
		return cleaned;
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
