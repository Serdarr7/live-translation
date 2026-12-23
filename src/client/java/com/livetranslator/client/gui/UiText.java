package com.livetranslator.client.gui;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.IllegalFormatException;
import java.util.Locale;

/**
 * Safe localization helper for Live Translator's own UI strings.
 * Resolves keys from {@code assets/livetranslator/lang/<code>.json} with English fallbacks so
 * Live Translator's menus stay readable even in unit tests or if a translation contains a typo.
 */
public final class UiText {
	private UiText() {
	}

	public static String str(String key, String fallback) {
		try {
			Language lang = Language.getInstance();
			if (lang != null) {
				String resolved = lang.getOrDefault(key, fallback);
				if (resolved != null && !resolved.isEmpty()) {
					return resolved;
				}
			}
		} catch (Throwable ignored) {
		}
		return fallback;
	}

	public static String str(String key, String fallback, Object... args) {
		String pattern = str(key, fallback);
		if (args == null || args.length == 0) {
			return pattern;
		}
		try {
			return String.format(Locale.ROOT, pattern, args);
		} catch (IllegalFormatException e) {
			try {
				return String.format(Locale.ROOT, fallback, args);
			} catch (IllegalFormatException ignored) {
				return fallback;
			}
		}
	}

	public static MutableComponent text(String key, String fallback) {
		return Component.translatableWithFallback(key, fallback);
	}

	public static MutableComponent text(String key, String fallback, Object... args) {
		return Component.literal(str(key, fallback, args));
	}
}
