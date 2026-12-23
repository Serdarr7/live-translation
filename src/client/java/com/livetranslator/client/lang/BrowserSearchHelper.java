package com.livetranslator.client.lang;

import java.text.Normalizer;

/**
 * Pure search matching and ranking helpers for the Translation Browser.
 * Prevents raw key ID prefixes (like "block.minecraft.*") from burying real text matches
 * unless the user explicitly types a key-like query (containing '.' or '_' between characters)
 * or selects the "Keys" search scope. Supports optional diacritic-insensitive matching.
 */
public final class BrowserSearchHelper {
	private BrowserSearchHelper() {
	}

	/**
	 * Returns true when the query looks like a Minecraft translation key ID —
	 * i.e. contains a '.' or '_' directly between two non-whitespace characters
	 * where at least one adjacent character is a letter (e.g. "block.minecraft", "gui.done", "oak_planks").
	 */
	public static boolean isKeyIdQuery(String query) {
		if (query == null || query.length() < 3) {
			return false;
		}
		int len = query.length();
		for (int i = 1; i < len - 1; i++) {
			char c = query.charAt(i);
			if (c == '.' || c == '_') {
				char prev = query.charAt(i - 1);
				char next = query.charAt(i + 1);
				if (!Character.isWhitespace(prev) && !Character.isWhitespace(next)
						&& (Character.isLetter(prev) || Character.isLetter(next))) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Strips accents/diacritics from an already-lowercased string for accent-insensitive search.
	 * Fast-paths pure ASCII strings with zero allocations.
	 */
	public static String foldDiacriticsLower(String textLower) {
		if (textLower == null || textLower.isEmpty()) {
			return "";
		}
		int len = textLower.length();
		boolean asciiOnly = true;
		for (int i = 0; i < len; i++) {
			if (textLower.charAt(i) >= 128) {
				asciiOnly = false;
				break;
			}
		}
		if (asciiOnly) {
			return textLower;
		}

		String decomposed = Normalizer.normalize(textLower, Normalizer.Form.NFD);
		StringBuilder sb = new StringBuilder(decomposed.length());
		for (int i = 0; i < decomposed.length(); i++) {
			char c = decomposed.charAt(i);
			int type = Character.getType(c);
			if (type == Character.NON_SPACING_MARK
					|| type == Character.COMBINING_SPACING_MARK
					|| type == Character.ENCLOSING_MARK) {
				continue;
			}
			sb.append(foldSpecialLatinLower(c));
		}
		return sb.toString();
	}

	private static char foldSpecialLatinLower(char c) {
		return switch (c) {
			case 'ı' -> 'i';
			case 'đ' -> 'd';
			case 'ł' -> 'l';
			case 'ø' -> 'o';
			case 'ħ' -> 'h';
			case 'ŧ' -> 't';
			default -> c;
		};
	}

	/**
	 * Scores how strongly {@code textLower} matches {@code queryLower}:
	 * 0 = no match, 1 = mid-word substring, 2 = word-start match, 3 = starts-with / exact match.
	 */
	public static int matchRank(String textLower, String queryLower) {
		return matchRank(textLower, queryLower, true);
	}

	/**
	 * Scores how strongly {@code textLower} matches {@code queryLower}, optionally ignoring diacritics.
	 * When {@code matchDiacritics} is false, {@code queryLower} should already be folded via {@link #foldDiacriticsLower(String)}.
	 */
	public static int matchRank(String textLower, String queryLower, boolean matchDiacritics) {
		if (textLower == null || textLower.isEmpty() || queryLower == null || queryLower.isEmpty()) {
			return 0;
		}
		String hay = matchDiacritics ? textLower : foldDiacriticsLower(textLower);
		int qLen = queryLower.length();
		int idx = hay.indexOf(queryLower);
		if (idx < 0) {
			return 0;
		}
		int best = 0;
		int pos = idx;
		while (pos >= 0) {
			boolean validEnd = !matchDiacritics
					|| pos + qLen >= hay.length()
					|| !isCombiningMark(hay.charAt(pos + qLen));
			if (validEnd) {
				if (pos == 0) {
					return 3;
				}
				if (!Character.isLetterOrDigit(hay.charAt(pos - 1))) {
					best = Math.max(best, 2);
				} else {
					best = Math.max(best, 1);
				}
			}
			pos = hay.indexOf(queryLower, pos + 1);
		}
		return best;
	}

	private static boolean isCombiningMark(char c) {
		int type = Character.getType(c);
		return type == Character.NON_SPACING_MARK
				|| type == Character.COMBINING_SPACING_MARK
				|| type == Character.ENCLOSING_MARK;
	}
}
