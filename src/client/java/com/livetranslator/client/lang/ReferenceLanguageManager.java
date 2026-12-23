package com.livetranslator.client.lang;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.config.TranslatorConfig;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.LanguageInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Loads user-selected reference languages from custom override files, Minecraft resources
 * across all loaded namespaces (vanilla + installed mods), or asset index objects.
 * Always keeps English (en_us) loaded internally as the master key index and tracks
 * which namespace owns each translation key.
 */
public final class ReferenceLanguageManager {
	public static final String VANILLA_NAMESPACE = "minecraft";

	public record RefLang(String code, String shortLabel, String displayName, boolean transliterated, int color) {
	}

	public record AvailableLang(String code, String displayName, boolean custom) {
	}

	public record NamespaceInfo(String id, String displayName, int keyCount) {
		public boolean isVanilla() {
			return VANILLA_NAMESPACE.equals(id);
		}
	}

	/**
	 * Merged view of discovered reference keys plus any extra/unindexed keys (e.g. translated custom
	 * keys from the active pack, uninstalled mod keys, or a picked key not declared in en_us.json).
	 */
	public record MergedKeyIndex(
			List<String> allKeys,
			List<String> modKeys,
			Map<String, String> keyToNamespace,
			Map<String, List<String>> keysByNamespace,
			List<NamespaceInfo> namespaces
	) {
		public List<String> keysForNamespace(String namespace) {
			if (namespace == null || namespace.isEmpty()) {
				return Collections.emptyList();
			}
			return keysByNamespace.getOrDefault(namespace, Collections.emptyList());
		}

		public String namespaceOf(String key) {
			if (key == null || key.isEmpty()) {
				return VANILLA_NAMESPACE;
			}
			return keyToNamespace.getOrDefault(key, VANILLA_NAMESPACE);
		}
	}

	private static final Set<String> RESERVED_KEY_PREFIXES = Set.of(
			"block", "item", "entity", "biome", "enchantment", "effect", "gui", "menu", "options",
			"key", "advancements", "subtitles", "death", "multiplayer", "chat", "commands", "stat",
			"gameMode", "container", "selectWorld", "selectServer", "controls", "soundCategory",
			"title", "connect", "disconnect", "narrator", "narration", "mco", "lanServer",
			"addServer", "createWorld", "difficulty", "inventory", "merchant", "spectatorMenu",
			"sign", "book", "attribute", "potion", "tipped_arrow", "lingering_potion",
			"splash_potion", "color", "argument", "parsing", "pack", "resourcePack", "dataPack",
			"telemetry", "accessibility", "tutorial", "demo", "debug", "sleep", "mount", "recipe",
			"gamerule", "generator", "flat_world_preset", "world_preset", "tag", "itemGroup"
	);

	private static final Set<String> SECOND_SEGMENT_NS_PREFIXES = Set.of(
			"block", "item", "entity", "biome", "enchantment", "effect", "stat", "subtitles",
			"advancements", "key", "container", "gui", "tooltip", "fluid", "sound",
			"trim_material", "trim_pattern", "painting_variant", "instrument", "jukebox_song",
			"upgrade", "itemGroup"
	);

	private static final Set<String> THIRD_SEGMENT_NS_PREFIXES = Set.of(
			"key.category", "tag.item", "tag.block", "tag.entity_type", "tag.fluid", "death.attack"
	);

	private static final int[] PALETTE = new int[]{
			0xFF8FD3FF,
			0xFFFFF59D,
			0xFFFF9E80,
			0xFFFFD180,
			0xFFC5E1A5,
			0xFFCE93D8,
			0xFF80DEEA,
			0xFFF48FB1
	};

	private volatile List<RefLang> activeLanguages = Collections.emptyList();
	private final Map<String, Map<String, String>> rawByLang = new ConcurrentHashMap<>();
	private final Map<String, Map<String, String>> rawLowerByLang = new ConcurrentHashMap<>();
	private final Map<String, Map<String, String>> rawFoldedByLang = new ConcurrentHashMap<>();
	private final Map<String, Map<String, String>> translitCacheByLang = new ConcurrentHashMap<>();
	private final Map<String, Map<String, String>> translitLowerByLang = new ConcurrentHashMap<>();
	private final Map<String, Map<String, String>> translitFoldedByLang = new ConcurrentHashMap<>();
	private final Map<String, String> statusByLang = new ConcurrentHashMap<>();
	private volatile Map<String, String> keyLowerCache = Collections.emptyMap();
	private volatile List<String> allKeys = Collections.emptyList();
	private volatile List<String> modKeys = Collections.emptyList();
	private volatile Map<String, String> keyToNamespace = Collections.emptyMap();
	private volatile Map<String, List<String>> keysByNamespace = Collections.emptyMap();
	private volatile List<NamespaceInfo> namespaces = Collections.emptyList();
	private volatile Map<String, String> namespaceDisplayNames = Collections.emptyMap();
	private volatile Set<String> knownNamespaces = Set.of(VANILLA_NAMESPACE);
	private volatile boolean loaded = false;

	private final AtomicInteger loadGeneration = new AtomicInteger(0);
	private final AtomicInteger prewarmVersion = new AtomicInteger(0);
	private final ExecutorService prewarmExecutor = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "livetranslator-prewarm");
		t.setDaemon(true);
		return t;
	});

	public boolean isLoaded() {
		return loaded;
	}

	public int getPrewarmVersion() {
		return prewarmVersion.get();
	}

	public void shutdown() {
		loadGeneration.incrementAndGet();
		prewarmExecutor.shutdownNow();
	}

	public List<RefLang> getActiveLanguages() {
		return activeLanguages;
	}

	public boolean hasAnyTransliteratedLanguage() {
		for (RefLang ref : activeLanguages) {
			if (ref.transliterated()) {
				return true;
			}
		}
		return false;
	}

	public List<String> getAllKeys() {
		return allKeys;
	}

	public List<String> getModKeys() {
		return modKeys;
	}

	public List<String> getKeysForNamespace(String namespace) {
		if (namespace == null || namespace.isEmpty()) {
			return Collections.emptyList();
		}
		return keysByNamespace.getOrDefault(namespace, Collections.emptyList());
	}

	/**
	 * Returns all discovered namespaces that own at least one translation key,
	 * with Vanilla ("minecraft") first followed by mod namespaces sorted by display name.
	 */
	public List<NamespaceInfo> getNamespaces() {
		return namespaces;
	}

	public boolean hasModNamespaces() {
		for (NamespaceInfo info : namespaces) {
			if (!info.isVanilla()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Returns the owning namespace for a discovered key, or null if the key was not loaded from references.
	 */
	public String getNamespace(String key) {
		if (key == null || key.isEmpty()) {
			return null;
		}
		return keyToNamespace.get(key);
	}

	/**
	 * Builds a merged key & namespace index combining all discovered reference keys with any extra
	 * unindexed keys (such as translated custom/server keys, uninstalled mod keys, or an initial
	 * picked key). Zero-copy fast path when all extra keys are already indexed.
	 */
	public MergedKeyIndex buildMergedKeyIndex(Collection<String> extraKeys,
											  Function<String, String> fallbackNamespaceLookup) {
		List<String> baseAll = this.allKeys;
		List<String> baseMod = this.modKeys;
		Map<String, String> baseOwners = this.keyToNamespace;
		Map<String, List<String>> baseByNs = this.keysByNamespace;
		List<NamespaceInfo> baseInfos = this.namespaces;

		List<String> additions = null;
		if (extraKeys != null && !extraKeys.isEmpty()) {
			Set<String> seenExtra = null;
			for (String key : extraKeys) {
				if (key == null || key.isEmpty() || baseOwners.containsKey(key)) {
					continue;
				}
				if (seenExtra == null) {
					seenExtra = new HashSet<>();
					additions = new ArrayList<>();
				}
				if (seenExtra.add(key)) {
					additions.add(key);
				}
			}
		}

		if (additions == null || additions.isEmpty()) {
			return new MergedKeyIndex(baseAll, baseMod, baseOwners, baseByNs, baseInfos);
		}

		List<String> mergedAll = new ArrayList<>(baseAll.size() + additions.size());
		mergedAll.addAll(baseAll);
		mergedAll.addAll(additions);
		Collections.sort(mergedAll);

		Map<String, String> owners = new HashMap<>(mergedAll.size() * 4 / 3 + 1);
		owners.putAll(baseOwners);
		for (String key : additions) {
			String ns = resolveNamespace(key);
			if ((ns == null || ns.isBlank()) && fallbackNamespaceLookup != null) {
				ns = fallbackNamespaceLookup.apply(key);
			}
			owners.put(key, TranslationPackManager.sanitizeNamespace(ns));
		}

		Map<String, List<String>> byNs = new HashMap<>();
		List<String> modOnly = new ArrayList<>();
		for (String key : mergedAll) {
			String ns = owners.getOrDefault(key, VANILLA_NAMESPACE);
			byNs.computeIfAbsent(ns, ignored -> new ArrayList<>()).add(key);
			if (!VANILLA_NAMESPACE.equals(ns)) {
				modOnly.add(key);
			}
		}

		Map<String, List<String>> immutableByNs = new HashMap<>(byNs.size() * 4 / 3 + 1);
		List<NamespaceInfo> modInfos = new ArrayList<>();
		NamespaceInfo vanillaInfo = null;
		for (Map.Entry<String, List<String>> entry : byNs.entrySet()) {
			String ns = entry.getKey();
			List<String> nsKeys = Collections.unmodifiableList(entry.getValue());
			immutableByNs.put(ns, nsKeys);
			String display = getNamespaceDisplayName(ns);
			if (display == null || display.isBlank()) {
				display = ns;
			}
			NamespaceInfo info = new NamespaceInfo(ns, display, nsKeys.size());
			if (VANILLA_NAMESPACE.equals(ns)) {
				vanillaInfo = info;
			} else {
				modInfos.add(info);
			}
		}
		modInfos.sort(Comparator.comparing(NamespaceInfo::displayName, String.CASE_INSENSITIVE_ORDER)
				.thenComparing(NamespaceInfo::id, String.CASE_INSENSITIVE_ORDER));
		List<NamespaceInfo> orderedInfos = new ArrayList<>(modInfos.size() + 1);
		if (vanillaInfo != null) {
			orderedInfos.add(vanillaInfo);
		}
		orderedInfos.addAll(modInfos);

		return new MergedKeyIndex(
				Collections.unmodifiableList(mergedAll),
				Collections.unmodifiableList(modOnly),
				Collections.unmodifiableMap(owners),
				Collections.unmodifiableMap(immutableByNs),
				Collections.unmodifiableList(orderedInfos)
		);
	}

	/**
	 * Resolves the owning namespace for {@code key}: checks exact discovered ownership first,
	 * then infers from key structure against known loaded namespaces, or returns null if undetermined.
	 */
	public String resolveNamespace(String key) {
		if (key == null || key.isEmpty()) {
			return null;
		}
		String owned = keyToNamespace.get(key);
		if (owned != null) {
			return owned;
		}
		return inferNamespaceFromKey(key, knownNamespaces);
	}

	public String getNamespaceDisplayName(String namespace) {
		if (namespace == null || namespace.isEmpty() || VANILLA_NAMESPACE.equals(namespace)) {
			return "Minecraft";
		}
		String cached = namespaceDisplayNames.get(namespace);
		if (cached != null) {
			return cached;
		}
		return lookupModDisplayName(namespace);
	}

	public String getRaw(String langCode, String key) {
		Map<String, String> map = rawByLang.get(langCode);
		if (map == null || key == null) {
			return "";
		}
		return map.getOrDefault(key, "");
	}

	public String getKeyLower(String key) {
		if (key == null) {
			return "";
		}
		String cached = keyLowerCache.get(key);
		return cached != null ? cached : key.toLowerCase(Locale.ROOT);
	}

	public String getRawLower(String langCode, String key) {
		Map<String, String> lowerMap = rawLowerByLang.get(langCode);
		if (lowerMap != null && key != null) {
			String cached = lowerMap.get(key);
			if (cached != null) {
				return cached;
			}
		}
		String raw = getRaw(langCode, key);
		return raw.isEmpty() ? "" : raw.toLowerCase(Locale.ROOT);
	}

	/**
	 * Returns the pre-lowercased and diacritic-folded text for fast accent-insensitive search.
	 */
	public String getRawFolded(String langCode, String key) {
		Map<String, String> foldedMap = rawFoldedByLang.get(langCode);
		if (foldedMap != null && key != null) {
			String cached = foldedMap.get(key);
			if (cached != null) {
				return cached;
			}
		}
		String lower = getRawLower(langCode, key);
		return lower.isEmpty() ? "" : BrowserSearchHelper.foldDiacriticsLower(lower);
	}

	public String getTransliterated(String langCode, String key) {
		String raw = getRaw(langCode, key);
		if (raw.isEmpty()) {
			return "";
		}
		if (!Transliterator.supports(langCode) && !Transliterator.containsTransliterableScript(raw)) {
			return raw;
		}
		Map<String, String> cache = translitCacheByLang.computeIfAbsent(langCode, ignored -> new ConcurrentHashMap<>());
		return cache.computeIfAbsent(key, ignored -> Transliterator.transliterate(langCode, raw));
	}

	/**
	 * Returns the pre-lowercased transliterated text if already cached (by background pre-warming
	 * or previous render), or null if not yet computed, avoiding main-thread stalls during search.
	 */
	public String getTransliteratedLowerIfCached(String langCode, String key) {
		if (langCode == null || key == null) {
			return null;
		}
		Map<String, String> lowerCache = translitLowerByLang.get(langCode);
		if (lowerCache != null) {
			String lower = lowerCache.get(key);
			if (lower != null) {
				return lower;
			}
		}
		Map<String, String> cache = translitCacheByLang.get(langCode);
		if (cache != null) {
			String tr = cache.get(key);
			if (tr != null) {
				String lower = tr.toLowerCase(Locale.ROOT);
				translitLowerByLang.computeIfAbsent(langCode, ignored -> new ConcurrentHashMap<>()).put(key, lower);
				return lower;
			}
		}
		return null;
	}

	/**
	 * Returns the pre-lowercased, diacritic-folded transliterated text if already cached,
	 * or null if not yet computed.
	 */
	public String getTransliteratedFoldedIfCached(String langCode, String key) {
		if (langCode == null || key == null) {
			return null;
		}
		Map<String, String> foldedCache = translitFoldedByLang.get(langCode);
		if (foldedCache != null) {
			String folded = foldedCache.get(key);
			if (folded != null) {
				return folded;
			}
		}
		String lower = getTransliteratedLowerIfCached(langCode, key);
		if (lower != null) {
			String folded = BrowserSearchHelper.foldDiacriticsLower(lower);
			translitFoldedByLang.computeIfAbsent(langCode, ignored -> new ConcurrentHashMap<>()).put(key, folded);
			return folded;
		}
		return null;
	}

	public boolean isLanguageAvailable(String langCode) {
		Map<String, String> map = rawByLang.get(langCode);
		return map != null && !map.isEmpty();
	}

	public String getStatus(String langCode) {
		return statusByLang.getOrDefault(langCode, "Not loaded");
	}

	public void loadAll(Minecraft client, Path packRoot, List<String> configuredCodes) {
		loadAll(client, client != null ? client.getResourceManager() : null, packRoot, configuredCodes);
	}

	public void loadAll(Minecraft client, ResourceManager resourceManager, Path packRoot, List<String> configuredCodes) {
		int gen = loadGeneration.incrementAndGet();
		rawByLang.clear();
		rawLowerByLang.clear();
		rawFoldedByLang.clear();
		translitCacheByLang.clear();
		translitLowerByLang.clear();
		translitFoldedByLang.clear();
		statusByLang.clear();
		keyLowerCache = Collections.emptyMap();
		keyToNamespace = Collections.emptyMap();
		keysByNamespace = Collections.emptyMap();
		namespaces = Collections.emptyList();
		namespaceDisplayNames = Collections.emptyMap();
		modKeys = Collections.emptyList();

		List<String> codes = new ArrayList<>();
		if (configuredCodes != null) {
			for (String code : configuredCodes) {
				String clean = TranslatorConfig.sanitizeLangCodeOrNull(code);
				if (clean != null && !codes.contains(clean)) {
					codes.add(clean);
				}
			}
		}
		if (codes.isEmpty()) {
			codes.add("en_us");
		}

		Map<String, String> knownNames = collectKnownLanguageNames(client);
		ResourceManager rm = (resourceManager != null) ? resourceManager : (client != null ? client.getResourceManager() : null);
		Path gameDir = client.gameDirectory.toPath();

		// Always load en_us first so it establishes authoritative key ownership across all namespaces
		List<String> toLoad = new ArrayList<>();
		toLoad.add("en_us");
		for (String code : codes) {
			if (!toLoad.contains(code)) {
				toLoad.add(code);
			}
		}

		List<String> scanNamespaces = orderNamespaces(rm != null ? rm.getNamespaces() : Set.of());
		// Lazily scan assets/indexes/*.json only if a language is missing from ResourceManager
		AtomicReference<Map<String, Path>> lazyAssetIndex = new AtomicReference<>();
		Map<String, String> discoveredOwners = new HashMap<>();

		for (String code : toLoad) {
			Map<String, String> loadedMap = loadLanguageAcrossNamespaces(
					rm, scanNamespaces, () -> {
						Map<String, Path> existing = lazyAssetIndex.get();
						if (existing == null) {
							existing = scanAssetIndex(gameDir, toLoad);
							lazyAssetIndex.set(existing);
						}
						return existing;
					}, gameDir, packRoot, code, discoveredOwners);
			if (loadedMap != null && !loadedMap.isEmpty()) {
				rawByLang.put(code, loadedMap);
				statusByLang.put(code, loadedMap.size() + " keys");
				LiveTranslatorClient.LOGGER.info("Loaded reference language {} ({} keys)", code, loadedMap.size());
			} else {
				statusByLang.put(code, "Missing");
				LiveTranslatorClient.LOGGER.warn("Reference language {} could not be found in resources, overrides, or asset index", code);
			}
		}

		List<RefLang> builtRefs = buildRefLangList(codes, knownNames, rawByLang);
		this.activeLanguages = Collections.unmodifiableList(builtRefs);

		Set<String> allKnownNs = new HashSet<>(scanNamespaces);
		allKnownNs.add(VANILLA_NAMESPACE);
		finalizeKeyIndex(discoveredOwners, allKnownNs, ReferenceLanguageManager::lookupModDisplayName);
		this.loaded = true;
		LiveTranslatorClient.LOGGER.info("Indexed {} keys across {} namespaces ({} modded keys)",
				this.allKeys.size(), this.namespaces.size(), this.modKeys.size());
		prewarmInBackground(gen, this.activeLanguages, this.allKeys);
	}

	/**
	 * Testable multi-namespace loader that populates this manager directly from per-namespace
	 * language maps (namespace -> (langCode -> (key -> value))) without requiring a running Minecraft client.
	 */
	void loadFromNamespaceMaps(List<String> configuredCodes,
							   Map<String, Map<String, Map<String, String>>> byNamespace,
							   Function<String, String> displayNameLookup) {
		loadGeneration.incrementAndGet();
		rawByLang.clear();
		rawLowerByLang.clear();
		rawFoldedByLang.clear();
		translitCacheByLang.clear();
		translitLowerByLang.clear();
		translitFoldedByLang.clear();
		statusByLang.clear();
		keyLowerCache = Collections.emptyMap();

		List<String> codes = new ArrayList<>();
		if (configuredCodes != null) {
			for (String code : configuredCodes) {
				String clean = TranslatorConfig.sanitizeLangCodeOrNull(code);
				if (clean != null && !codes.contains(clean)) {
					codes.add(clean);
				}
			}
		}
		if (codes.isEmpty()) {
			codes.add("en_us");
		}

		List<String> toLoad = new ArrayList<>();
		toLoad.add("en_us");
		for (String code : codes) {
			if (!toLoad.contains(code)) {
				toLoad.add(code);
			}
		}

		List<String> orderedNs = orderNamespaces(byNamespace != null ? byNamespace.keySet() : Set.of());
		Map<String, String> discoveredOwners = new HashMap<>();

		for (String code : toLoad) {
			Map<String, String> merged = new LinkedHashMap<>();
			for (String ns : orderedNs) {
				Map<String, Map<String, String>> langs = byNamespace != null ? byNamespace.get(ns) : null;
				Map<String, String> entries = langs != null ? langs.get(code) : null;
				if (entries == null || entries.isEmpty()) {
					continue;
				}
				for (Map.Entry<String, String> e : entries.entrySet()) {
					if (e.getKey() == null || e.getKey().isEmpty() || e.getValue() == null) {
						continue;
					}
					if (VANILLA_NAMESPACE.equals(ns)) {
						merged.put(e.getKey(), e.getValue());
					} else {
						merged.putIfAbsent(e.getKey(), e.getValue());
					}
					discoveredOwners.putIfAbsent(e.getKey(), ns);
				}
			}
			if (!merged.isEmpty()) {
				rawByLang.put(code, merged);
				statusByLang.put(code, merged.size() + " keys");
			} else {
				statusByLang.put(code, "Missing");
			}
		}

		this.activeLanguages = Collections.unmodifiableList(buildRefLangList(codes, Map.of(), rawByLang));
		Set<String> allKnownNs = new HashSet<>(orderedNs);
		allKnownNs.add(VANILLA_NAMESPACE);
		finalizeKeyIndex(discoveredOwners, allKnownNs,
				displayNameLookup != null ? displayNameLookup : ReferenceLanguageManager::lookupModDisplayName);
		this.loaded = true;
	}

	private void finalizeKeyIndex(Map<String, String> discoveredOwners,
								  Set<String> allKnownNs,
								  Function<String, String> displayNameLookup) {
		Map<String, String> en = rawByLang.get("en_us");
		List<String> keys = new ArrayList<>();
		if (en != null) {
			keys.addAll(en.keySet());
		} else {
			Set<String> seen = new HashSet<>();
			for (Map<String, String> map : rawByLang.values()) {
				for (String k : map.keySet()) {
					if (seen.add(k)) {
						keys.add(k);
					}
				}
			}
		}
		Collections.sort(keys);
		this.allKeys = Collections.unmodifiableList(keys);

		Map<String, String> owners = new HashMap<>(keys.size() * 4 / 3 + 1);
		Map<String, List<String>> byNs = new HashMap<>();
		List<String> modOnly = new ArrayList<>();
		for (String k : keys) {
			String ns = discoveredOwners.getOrDefault(k, VANILLA_NAMESPACE);
			owners.put(k, ns);
			byNs.computeIfAbsent(ns, ignored -> new ArrayList<>()).add(k);
			if (!VANILLA_NAMESPACE.equals(ns)) {
				modOnly.add(k);
			}
		}

		Map<String, List<String>> immutableByNs = new HashMap<>(byNs.size() * 4 / 3 + 1);
		Map<String, String> displayNames = new HashMap<>(byNs.size() * 4 / 3 + 1);
		List<NamespaceInfo> modInfos = new ArrayList<>();
		NamespaceInfo vanillaInfo = null;

		for (Map.Entry<String, List<String>> entry : byNs.entrySet()) {
			String ns = entry.getKey();
			List<String> nsKeys = Collections.unmodifiableList(entry.getValue());
			immutableByNs.put(ns, nsKeys);
			String display = VANILLA_NAMESPACE.equals(ns) ? "Minecraft" : displayNameLookup.apply(ns);
			if (display == null || display.isBlank()) {
				display = ns;
			}
			displayNames.put(ns, display);
			NamespaceInfo info = new NamespaceInfo(ns, display, nsKeys.size());
			if (VANILLA_NAMESPACE.equals(ns)) {
				vanillaInfo = info;
			} else {
				modInfos.add(info);
			}
		}

		modInfos.sort(Comparator.comparing(NamespaceInfo::displayName, String.CASE_INSENSITIVE_ORDER)
				.thenComparing(NamespaceInfo::id, String.CASE_INSENSITIVE_ORDER));
		List<NamespaceInfo> orderedInfos = new ArrayList<>(modInfos.size() + 1);
		if (vanillaInfo != null) {
			orderedInfos.add(vanillaInfo);
		}
		orderedInfos.addAll(modInfos);

		Set<String> knownCopy = new HashSet<>(allKnownNs);
		knownCopy.addAll(immutableByNs.keySet());
		knownCopy.add(VANILLA_NAMESPACE);

		this.keyToNamespace = Collections.unmodifiableMap(owners);
		this.keysByNamespace = Collections.unmodifiableMap(immutableByNs);
		this.modKeys = Collections.unmodifiableList(modOnly);
		this.namespaces = Collections.unmodifiableList(orderedInfos);
		this.namespaceDisplayNames = Collections.unmodifiableMap(displayNames);
		this.knownNamespaces = Collections.unmodifiableSet(knownCopy);
	}

	static List<String> orderNamespaces(Set<String> rawNamespaces) {
		List<String> others = new ArrayList<>();
		if (rawNamespaces != null) {
			for (String ns : rawNamespaces) {
				if (ns != null && !ns.isEmpty() && !VANILLA_NAMESPACE.equals(ns)) {
					others.add(ns);
				}
			}
		}
		others.sort(String.CASE_INSENSITIVE_ORDER);
		List<String> ordered = new ArrayList<>(others.size() + 1);
		ordered.add(VANILLA_NAMESPACE);
		ordered.addAll(others);
		return ordered;
	}

	/**
	 * Attempts to infer a non-vanilla mod namespace from a translation key's structure
	 * (e.g. {@code block.create.cogwheel}, {@code key.category.livetranslator.main},
	 * or {@code modmenu.title}) when the key was not present in loaded en_us references.
	 */
	public static String inferNamespaceFromKey(String key, Set<String> knownNamespaces) {
		if (key == null || key.isEmpty() || knownNamespaces == null || knownNamespaces.isEmpty()) {
			return null;
		}
		int dot1 = key.indexOf('.');
		if (dot1 <= 0 || dot1 >= key.length() - 1) {
			return null;
		}
		String seg1 = key.substring(0, dot1);
		int dot2 = key.indexOf('.', dot1 + 1);
		if (dot2 > dot1 + 1) {
			String seg2 = key.substring(dot1 + 1, dot2);
			// 3-part prefix like key.category.<ns>.* or tag.item.<ns>.*
			int dot3 = key.indexOf('.', dot2 + 1);
			if (dot3 > dot2 + 1) {
				String prefix2 = seg1 + "." + seg2;
				if (THIRD_SEGMENT_NS_PREFIXES.contains(prefix2)) {
					String seg3 = key.substring(dot2 + 1, dot3);
					if (!VANILLA_NAMESPACE.equals(seg3) && knownNamespaces.contains(seg3)) {
						return seg3;
					}
				}
			}
			// 2-part prefix like block.<ns>.* or item.<ns>.*
			if (SECOND_SEGMENT_NS_PREFIXES.contains(seg1)
					&& !VANILLA_NAMESPACE.equals(seg2)
					&& knownNamespaces.contains(seg2)) {
				return seg2;
			}
		}
		// Direct mod-prefixed key like modmenu.title or jei.tooltip.error
		if (!VANILLA_NAMESPACE.equals(seg1)
				&& !RESERVED_KEY_PREFIXES.contains(seg1)
				&& knownNamespaces.contains(seg1)) {
			return seg1;
		}
		return null;
	}

	private static String lookupModDisplayName(String namespace) {
		if (namespace == null || namespace.isEmpty() || VANILLA_NAMESPACE.equals(namespace)) {
			return "Minecraft";
		}
		if ("realms".equals(namespace)) {
			return "Realms";
		}
		try {
			return FabricLoader.getInstance()
					.getModContainer(namespace)
					.map(c -> c.getMetadata().getName())
					.filter(name -> name != null && !name.isBlank())
					.orElse(namespace);
		} catch (Throwable ignored) {
			return namespace;
		}
	}

	private void prewarmInBackground(int gen, List<RefLang> refs, List<String> keys) {
		if (prewarmExecutor.isShutdown()) {
			return;
		}
		prewarmExecutor.execute(() -> {
			if (loadGeneration.get() != gen) {
				return;
			}
			// 1. Pre-lowercase all keys for instant Browser search
			Map<String, String> lowerKeys = new HashMap<>(keys.size() * 4 / 3 + 1);
			for (int i = 0; i < keys.size(); i++) {
				if ((i & 255) == 0 && loadGeneration.get() != gen) {
					return;
				}
				String k = keys.get(i);
				lowerKeys.put(k, k.toLowerCase(Locale.ROOT));
			}
			if (loadGeneration.get() != gen) {
				return;
			}
			this.keyLowerCache = lowerKeys;

			// 2. Pre-lowercase + diacritic-fold raw strings for en_us and active reference languages
			List<String> langCodes = new ArrayList<>();
			langCodes.add("en_us");
			for (RefLang ref : refs) {
				if (!langCodes.contains(ref.code())) {
					langCodes.add(ref.code());
				}
			}
			for (String code : langCodes) {
				if (loadGeneration.get() != gen) {
					return;
				}
				Map<String, String> rawMap = rawByLang.get(code);
				if (rawMap == null || rawMap.isEmpty()) {
					continue;
				}
				Map<String, String> lowerMap = new ConcurrentHashMap<>(rawMap.size() * 4 / 3 + 1);
				Map<String, String> foldedMap = new ConcurrentHashMap<>(rawMap.size() * 4 / 3 + 1);
				int n = 0;
				for (Map.Entry<String, String> entry : rawMap.entrySet()) {
					if ((++n & 255) == 0 && loadGeneration.get() != gen) {
						return;
					}
					String v = entry.getValue();
					if (v != null && !v.isEmpty()) {
						String lower = v.toLowerCase(Locale.ROOT);
						lowerMap.put(entry.getKey(), lower);
						foldedMap.put(entry.getKey(), BrowserSearchHelper.foldDiacriticsLower(lower));
					}
				}
				if (loadGeneration.get() != gen) {
					return;
				}
				rawLowerByLang.put(code, lowerMap);
				rawFoldedByLang.put(code, foldedMap);
			}

			// 3. Pre-warm transliteration + lowercase + diacritic-folded caches for non-Latin reference languages
			for (RefLang ref : refs) {
				if (!ref.transliterated()) {
					continue;
				}
				if (loadGeneration.get() != gen) {
					return;
				}
				Map<String, String> rawMap = rawByLang.get(ref.code());
				if (rawMap == null || rawMap.isEmpty()) {
					continue;
				}
				Map<String, String> trCache = new ConcurrentHashMap<>(rawMap.size() * 4 / 3 + 1);
				Map<String, String> trLower = new ConcurrentHashMap<>(rawMap.size() * 4 / 3 + 1);
				Map<String, String> trFolded = new ConcurrentHashMap<>(rawMap.size() * 4 / 3 + 1);
				int n = 0;
				for (Map.Entry<String, String> entry : rawMap.entrySet()) {
					if ((++n & 127) == 0 && loadGeneration.get() != gen) {
						return;
					}
					String raw = entry.getValue();
					if (raw == null || raw.isEmpty()) {
						continue;
					}
					String k = entry.getKey();
					String tr = Transliterator.transliterate(ref.code(), raw);
					String lower = tr.toLowerCase(Locale.ROOT);
					trCache.put(k, tr);
					trLower.put(k, lower);
					trFolded.put(k, BrowserSearchHelper.foldDiacriticsLower(lower));
				}
				if (loadGeneration.get() != gen) {
					return;
				}
				translitCacheByLang.put(ref.code(), trCache);
				translitLowerByLang.put(ref.code(), trLower);
				translitFoldedByLang.put(ref.code(), trFolded);
			}

			if (loadGeneration.get() == gen) {
				prewarmVersion.incrementAndGet();
			}
		});
	}

	/**
	 * Discovers all languages available from Minecraft's LanguageManager and any custom ref_*.json files.
	 */
	public static List<AvailableLang> discoverAvailableLanguages(Minecraft client, Path packRoot) {
		Map<String, AvailableLang> byCode = new TreeMap<>();
		if (client != null && client.getLanguageManager() != null) {
			for (Map.Entry<String, LanguageInfo> entry : client.getLanguageManager().getLanguages().entrySet()) {
				String code = TranslatorConfig.sanitizeLangCodeOrNull(entry.getKey());
				if (code == null) {
					continue;
				}
				LanguageInfo info = entry.getValue();
				String name = info.name();
				String region = info.region();
				String display = (region != null && !region.isEmpty() && !region.equalsIgnoreCase(name))
						? (name + " (" + region + ")")
						: name;
				byCode.put(code, new AvailableLang(code, display, false));
			}
		}
		if (!byCode.containsKey("en_us")) {
			byCode.put("en_us", new AvailableLang("en_us", "English (US)", false));
		}

		// Scan custom ref_*.json files in active pack folder and config/livetranslator/refs/
		if (packRoot != null) {
			scanCustomRefFiles(packRoot, byCode);
		}
		if (client != null) {
			Path globalRefs = client.gameDirectory.toPath()
					.resolve("config").resolve(LiveTranslatorClient.MOD_ID).resolve("refs");
			scanCustomRefFiles(globalRefs, byCode);
		}

		List<AvailableLang> list = new ArrayList<>(byCode.values());
		list.sort(Comparator.comparing(AvailableLang::code));
		return list;
	}

	private static void scanCustomRefFiles(Path dir, Map<String, AvailableLang> out) {
		if (!Files.isDirectory(dir)) {
			return;
		}
		try (Stream<Path> files = Files.list(dir)) {
			files.filter(Files::isRegularFile).forEach(path -> {
				String fn = path.getFileName().toString();
				if (fn.startsWith("ref_") && fn.endsWith(".json") && fn.length() > 9) {
					String rawCode = fn.substring(4, fn.length() - 5);
					String code = TranslatorConfig.sanitizeLangCodeOrNull(rawCode);
					if (code != null && !out.containsKey(code)) {
						out.put(code, new AvailableLang(code, code.toUpperCase(Locale.ROOT) + " (custom file)", true));
					}
				}
			});
		} catch (IOException ignored) {
		}
	}

	private static Map<String, String> collectKnownLanguageNames(Minecraft client) {
		Map<String, String> names = new HashMap<>();
		if (client != null && client.getLanguageManager() != null) {
			for (Map.Entry<String, LanguageInfo> entry : client.getLanguageManager().getLanguages().entrySet()) {
				String code = TranslatorConfig.sanitizeLangCodeOrNull(entry.getKey());
				if (code != null) {
					names.put(code, entry.getValue().name());
				}
			}
		}
		return names;
	}

	private static List<RefLang> buildRefLangList(List<String> codes, Map<String, String> knownNames,
												  Map<String, Map<String, String>> loadedByLang) {
		// Count primary subtag frequency so e.g. en_us + en_gb disambiguate cleanly
		Map<String, Integer> prefixCounts = new HashMap<>();
		for (String code : codes) {
			String prefix = primarySubtag(code);
			prefixCounts.merge(prefix, 1, Integer::sum);
		}

		List<RefLang> list = new ArrayList<>(codes.size());
		for (int i = 0; i < codes.size(); i++) {
			String code = codes.get(i);
			String prefix = primarySubtag(code);
			String shortLabel = prefixCounts.getOrDefault(prefix, 0) > 1
					? code.toUpperCase(Locale.ROOT)
					: prefix.toUpperCase(Locale.ROOT);
			if (shortLabel.length() > 5) {
				shortLabel = shortLabel.substring(0, 5);
			}
			boolean translit = Transliterator.supports(code) || sampleContainsTransliterableScript(loadedByLang.get(code));
			String baseName = knownNames.getOrDefault(code, code.toUpperCase(Locale.ROOT));
			String displayName = translit ? (baseName + " (translit.)") : baseName;
			int color = PALETTE[i % PALETTE.length];
			list.add(new RefLang(code, shortLabel, displayName, translit, color));
		}
		return list;
	}

	private static boolean sampleContainsTransliterableScript(Map<String, String> map) {
		if (map == null || map.isEmpty()) {
			return false;
		}
		int checked = 0;
		for (String val : map.values()) {
			if (Transliterator.containsTransliterableScript(val)) {
				return true;
			}
			if (++checked >= 25) {
				break;
			}
		}
		return false;
	}

	private static String primarySubtag(String code) {
		int idx = code.indexOf('_');
		return idx > 0 ? code.substring(0, idx) : code;
	}

	private Map<String, String> loadLanguageAcrossNamespaces(ResourceManager rm,
															 List<String> scanNamespaces,
															 java.util.function.Supplier<Map<String, Path>> assetIndexSupplier,
															 Path gameDir,
															 Path packRoot,
															 String code,
															 Map<String, String> discoveredOwners) {
		Map<String, String> merged = new LinkedHashMap<>();

		// 1. Vanilla (minecraft) namespace: ResourceManager stack, falling back lazily to asset index
		Map<String, String> vanilla = loadNamespaceFromResourceManager(rm, VANILLA_NAMESPACE, code);
		if (vanilla == null || vanilla.isEmpty()) {
			Map<String, Path> assetIndex = assetIndexSupplier.get();
			Path indexedPath = assetIndex != null ? assetIndex.get("minecraft/lang/" + code + ".json") : null;
			if (indexedPath != null) {
				vanilla = tryLoadJsonFile(indexedPath, code);
			}
		}
		if (vanilla != null && !vanilla.isEmpty()) {
			for (Map.Entry<String, String> entry : vanilla.entrySet()) {
				merged.put(entry.getKey(), entry.getValue());
				discoveredOwners.putIfAbsent(entry.getKey(), VANILLA_NAMESPACE);
			}
		}

		// 2. All non-vanilla namespaces (installed mods & resource packs) from ResourceManager
		for (String ns : scanNamespaces) {
			if (VANILLA_NAMESPACE.equals(ns)) {
				continue;
			}
			Map<String, String> modLang = loadNamespaceFromResourceManager(rm, ns, code);
			if (modLang != null && !modLang.isEmpty()) {
				for (Map.Entry<String, String> entry : modLang.entrySet()) {
					String key = entry.getKey();
					merged.putIfAbsent(key, entry.getValue());
					discoveredOwners.putIfAbsent(key, ns);
				}
			}
		}

		// 3. Global custom reference override: config/livetranslator/refs/ref_<code>.json
		Path globalRef = gameDir.resolve("config")
				.resolve(LiveTranslatorClient.MOD_ID)
				.resolve("refs")
				.resolve("ref_" + code + ".json");
		Map<String, String> fromGlobal = tryLoadJsonFile(globalRef, code);
		if (fromGlobal != null && !fromGlobal.isEmpty()) {
			for (Map.Entry<String, String> entry : fromGlobal.entrySet()) {
				merged.put(entry.getKey(), entry.getValue());
				discoveredOwners.putIfAbsent(entry.getKey(), VANILLA_NAMESPACE);
			}
		}

		// 4. Custom/override file inside active pack folder: <packRoot>/ref_<code>.json
		if (packRoot != null) {
			Map<String, String> fromPack = tryLoadJsonFile(packRoot.resolve("ref_" + code + ".json"), code);
			if (fromPack != null && !fromPack.isEmpty()) {
				for (Map.Entry<String, String> entry : fromPack.entrySet()) {
					merged.put(entry.getKey(), entry.getValue());
					discoveredOwners.putIfAbsent(entry.getKey(), VANILLA_NAMESPACE);
				}
			}
		}

		return merged.isEmpty() ? null : merged;
	}

	private static Map<String, String> loadNamespaceFromResourceManager(ResourceManager rm, String namespace, String code) {
		if (rm == null || namespace == null || namespace.isEmpty()) {
			return null;
		}
		Identifier id;
		try {
			id = Identifier.fromNamespaceAndPath(namespace, "lang/" + code + ".json");
		} catch (Exception e) {
			return null;
		}
		try {
			List<Resource> stack = rm.getResourceStack(id);
			if (stack == null || stack.isEmpty()) {
				return null;
			}
			Map<String, String> merged = new LinkedHashMap<>();
			for (Resource resource : stack) {
				try (Reader reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
					merged.putAll(parseJsonLang(reader));
				} catch (Exception e) {
					LiveTranslatorClient.LOGGER.debug("Failed reading {} from {}: {}", id, resource.sourcePackId(), e.getMessage());
				}
			}
			return merged.isEmpty() ? null : merged;
		} catch (Exception e) {
			LiveTranslatorClient.LOGGER.debug("ResourceManager lookup failed for {}: {}", id, e.getMessage());
			return null;
		}
	}

	private static Map<String, String> tryLoadJsonFile(Path file, String code) {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			Map<String, String> parsed = parseJsonLang(reader);
			if (!parsed.isEmpty()) {
				return parsed;
			}
		} catch (Exception e) {
			LiveTranslatorClient.LOGGER.warn("Failed reading reference {} at {}", code, file, e);
		}
		return null;
	}

	private Map<String, Path> scanAssetIndex(Path gameDir, List<String> codes) {
		Map<String, Path> result = new HashMap<>();
		Path assetsDir = gameDir.resolve("assets");
		Path indexesDir = assetsDir.resolve("indexes");
		Path objectsDir = assetsDir.resolve("objects");
		if (!Files.isDirectory(indexesDir) || !Files.isDirectory(objectsDir)) {
			return result;
		}

		try (Stream<Path> stream = Files.list(indexesDir)) {
			List<Path> jsonFiles = stream
					.filter(p -> p.getFileName().toString().endsWith(".json"))
					.sorted(Comparator.comparingLong(ReferenceLanguageManager::lastModifiedSafe).reversed())
					.toList();

			for (Path indexFile : jsonFiles) {
				try (Reader reader = Files.newBufferedReader(indexFile, StandardCharsets.UTF_8)) {
					JsonElement root = JsonParser.parseReader(reader);
					if (root == null || !root.isJsonObject()) {
						continue;
					}
					JsonObject objects = root.getAsJsonObject().getAsJsonObject("objects");
					if (objects == null) {
						continue;
					}
					for (String code : codes) {
						String assetKey = "minecraft/lang/" + code + ".json";
						if (result.containsKey(assetKey)) {
							continue;
						}
						if (objects.has(assetKey)) {
							JsonObject entry = objects.getAsJsonObject(assetKey);
							if (entry.has("hash")) {
								String hash = entry.get("hash").getAsString();
								if (hash.length() >= 2) {
									Path objPath = objectsDir.resolve(hash.substring(0, 2)).resolve(hash);
									if (Files.isRegularFile(objPath)) {
										result.put(assetKey, objPath);
									}
								}
							}
						}
					}
					if (result.size() >= codes.size()) {
						break;
					}
				} catch (Exception ignored) {
				}
			}
		} catch (IOException ignored) {
		}
		return result;
	}

	private static long lastModifiedSafe(Path path) {
		try {
			return Files.getLastModifiedTime(path).toMillis();
		} catch (IOException e) {
			return 0L;
		}
	}

	private static Map<String, String> parseJsonLang(Reader reader) {
		Map<String, String> map = new LinkedHashMap<>();
		JsonElement root = JsonParser.parseReader(reader);
		if (root != null && root.isJsonObject()) {
			JsonObject obj = root.getAsJsonObject();
			for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
				if (entry.getValue().isJsonPrimitive()) {
					map.put(entry.getKey(), entry.getValue().getAsString());
				}
			}
		}
		return map;
	}
}
