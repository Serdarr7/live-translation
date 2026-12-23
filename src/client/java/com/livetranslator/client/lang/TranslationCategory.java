package com.livetranslator.client.lang;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public enum TranslationCategory {
	ALL("All", ""),
	BLOCK("Blocks", "block."),
	ITEM("Items", "item."),
	ENTITY("Entities", "entity."),
	BIOME("Biomes", "biome."),
	ENCHANTMENT("Enchantments", "enchantment."),
	EFFECT("Effects", "effect."),
	POTION("Potions", "item.minecraft.potion."),
	GUI("GUI", "gui."),
	MENU("Menu", "menu."),
	OPTIONS("Options", "options."),
	CONTROLS("Controls / Keys", "key."),
	ADVANCEMENTS("Advancements", "advancements."),
	SUBTITLES("Subtitles", "subtitles."),
	DEATH("Death Messages", "death."),
	MULTIPLAYER("Multiplayer", "multiplayer."),
	CHAT("Chat", "chat."),
	COMMANDS("Commands", "commands."),
	STAT("Stats", "stat."),
	GAMEMODE("Game Modes", "gameMode."),
	OTHER("Other", "");

	private static final TranslationCategory[] VALUES = values();
	private static final List<TranslationCategory> ORDERED = List.of(VALUES);
	private static final Map<String, TranslationCategory> BY_FIRST_SEGMENT = buildPrefixMap();

	private final String displayName;
	private final String prefix;

	TranslationCategory(String displayName, String prefix) {
		this.displayName = displayName;
		this.prefix = prefix;
	}

	private static Map<String, TranslationCategory> buildPrefixMap() {
		Map<String, TranslationCategory> map = new HashMap<>(VALUES.length * 2);
		for (TranslationCategory cat : VALUES) {
			if (cat != ALL && cat != OTHER && cat != POTION && cat.prefix.endsWith(".")) {
				map.put(cat.prefix.substring(0, cat.prefix.length() - 1), cat);
			}
		}
		return Map.copyOf(map);
	}

	public String displayName() {
		return displayName;
	}

	public String translationKey() {
		return "livetranslator.category." + name().toLowerCase(Locale.ROOT);
	}

	/**
	 * Classifies a key into its single primary category (BLOCK..GAMEMODE or OTHER) in O(1) time.
	 * Note that potion keys return ITEM here and also match {@link #POTION}.
	 */
	public static TranslationCategory primaryFor(String key) {
		if (key == null || key.isEmpty()) {
			return OTHER;
		}
		int dot = key.indexOf('.');
		if (dot <= 0) {
			return OTHER;
		}
		return BY_FIRST_SEGMENT.getOrDefault(key.substring(0, dot), OTHER);
	}

	public boolean matches(String key) {
		if (key == null) {
			return false;
		}
		if (this == ALL) {
			return true;
		}
		if (this == POTION) {
			return isPotionKey(key);
		}
		if (this == OTHER) {
			return primaryFor(key) == OTHER;
		}
		return key.startsWith(prefix);
	}

	private static boolean isPotionKey(String key) {
		if (!key.startsWith("item.")) {
			return false;
		}
		int nsDot = key.indexOf('.', 5);
		if (nsDot <= 5 || nsDot >= key.length() - 1) {
			return false;
		}
		String rest = key.substring(nsDot + 1);
		return rest.startsWith("potion.")
				|| rest.startsWith("splash_potion.")
				|| rest.startsWith("lingering_potion.")
				|| rest.startsWith("tipped_arrow.")
				|| rest.equals("potion")
				|| rest.equals("splash_potion")
				|| rest.equals("lingering_potion")
				|| rest.equals("tipped_arrow");
	}

	public static List<TranslationCategory> ordered() {
		return ORDERED;
	}
}
