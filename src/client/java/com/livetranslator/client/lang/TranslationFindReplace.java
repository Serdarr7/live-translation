package com.livetranslator.client.lang;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Plain-text batch Find & Replace across translated entries, with before -> after preview,
 * optional Match Case and Match Accents (diacritics), and atomic Undo/Redo batch recording.
 */
public final class TranslationFindReplace {
	public record Span(int start, int end) {
	}

	public record MatchPreview(
			String key,
			String before,
			String after,
			int occurrences,
			List<Span> beforeSpans,
			List<Span> afterSpans
	) {
		public boolean hasChange() {
			return !before.equals(after);
		}
	}

	private record FoldedText(String text, int[] origStart, int[] origEnd) {
	}

	private TranslationFindReplace() {
	}

	/**
	 * Searches all translated entries for literal occurrences of {@code findText} (matching diacritics).
	 */
	public static List<MatchPreview> preview(Map<String, String> translations,
											 String findText,
											 String replaceText,
											 boolean caseSensitive) {
		return preview(translations, findText, replaceText, caseSensitive, true);
	}

	/**
	 * Searches all translated entries for literal occurrences of {@code findText}
	 * and builds a sorted preview list of before -> after diffs.
	 *
	 * @param caseSensitive   when false, ignores letter case
	 * @param matchDiacritics when false, ignores accents/diacritics (e.g. e matches ê/é, s matches ş, i matches ı/İ)
	 */
	public static List<MatchPreview> preview(Map<String, String> translations,
											 String findText,
											 String replaceText,
											 boolean caseSensitive,
											 boolean matchDiacritics) {
		if (translations == null || translations.isEmpty() || findText == null || findText.isEmpty()) {
			return Collections.emptyList();
		}
		String repl = replaceText == null ? "" : replaceText;
		List<MatchPreview> results = new ArrayList<>();

		String foldedFind = matchDiacritics ? null : foldForDiacriticInsensitive(findText, caseSensitive).text();
		boolean useDiacriticFolding = !matchDiacritics && foldedFind != null && !foldedFind.isEmpty();

		for (Map.Entry<String, String> entry : translations.entrySet()) {
			String key = entry.getKey();
			String before = entry.getValue();
			if (key == null || key.isEmpty() || before == null || before.isEmpty()) {
				continue;
			}
			MatchPreview match = useDiacriticFolding
					? matchEntryDiacriticInsensitive(key, before, foldedFind, repl, caseSensitive)
					: matchEntryExactChars(key, before, findText, repl, caseSensitive);
			if (match != null) {
				results.add(match);
			}
		}

		results.sort(Comparator.comparing(MatchPreview::key, String.CASE_INSENSITIVE_ORDER));
		return results;
	}

	static MatchPreview matchEntryExactChars(String key, String before, String findText,
											 String replaceText, boolean caseSensitive) {
		int findLen = findText.length();
		int srcLen = before.length();
		if (findLen == 0 || srcLen < findLen) {
			return null;
		}

		StringBuilder afterBuilder = null;
		List<Span> beforeSpans = null;
		List<Span> afterSpans = null;
		int count = 0;
		int i = 0;
		int lastCopy = 0;

		boolean findEndsWithCombining = isCombiningMark(findText.charAt(findLen - 1));
		while (i <= srcLen - findLen) {
			if (regionMatchesStrictDiacritics(before, i, findText, caseSensitive)
					&& (findEndsWithCombining || i + findLen >= srcLen || !isCombiningMark(before.charAt(i + findLen)))) {
				if (afterBuilder == null) {
					afterBuilder = new StringBuilder(srcLen + 16);
					beforeSpans = new ArrayList<>(2);
					afterSpans = new ArrayList<>(2);
				}
				afterBuilder.append(before, lastCopy, i);
				beforeSpans.add(new Span(i, i + findLen));
				int afterStart = afterBuilder.length();
				afterBuilder.append(replaceText);
				int afterEnd = afterBuilder.length();
				if (afterEnd > afterStart) {
					afterSpans.add(new Span(afterStart, afterEnd));
				}
				count++;
				i += findLen;
				lastCopy = i;
			} else {
				i++;
			}
		}

		if (count == 0) {
			return null;
		}
		afterBuilder.append(before, lastCopy, srcLen);
		String after = afterBuilder.toString();
		return new MatchPreview(
				key,
				before,
				after,
				count,
				Collections.unmodifiableList(beforeSpans),
				Collections.unmodifiableList(afterSpans)
		);
	}

	private static boolean regionMatchesStrictDiacritics(String text, int offset, String needle, boolean caseSensitive) {
		if (caseSensitive) {
			return text.regionMatches(false, offset, needle, 0, needle.length());
		}
		int len = needle.length();
		for (int k = 0; k < len; k++) {
			char a = text.charAt(offset + k);
			char b = needle.charAt(k);
			if (a == b) {
				continue;
			}
			// Preserve dotted vs dotless distinction (i != ı, I != İ, İ != ı) when Match Accents is ON
			if ((a == 'i' && b == '\u0131') || (a == '\u0131' && b == 'i')
					|| (a == 'I' && b == '\u0130') || (a == '\u0130' && b == 'I')
					|| (a == '\u0130' && b == '\u0131') || (a == '\u0131' && b == '\u0130')) {
				return false;
			}
			char ua = Character.toUpperCase(a);
			char ub = Character.toUpperCase(b);
			if (ua != ub && Character.toLowerCase(ua) != Character.toLowerCase(ub)) {
				return false;
			}
		}
		return true;
	}

	private static MatchPreview matchEntryDiacriticInsensitive(String key, String before,
															   String foldedFind, String replaceText,
															   boolean caseSensitive) {
		FoldedText foldedSrc = foldForDiacriticInsensitive(before, caseSensitive);
		String hay = foldedSrc.text();
		int findLen = foldedFind.length();
		int hayLen = hay.length();
		if (findLen == 0 || hayLen < findLen) {
			return null;
		}

		StringBuilder afterBuilder = null;
		List<Span> beforeSpans = null;
		List<Span> afterSpans = null;
		int count = 0;
		int i = 0;
		int lastCopyOrig = 0;

		while (i <= hayLen - findLen) {
			if (hay.regionMatches(false, i, foldedFind, 0, findLen)) {
				int origMatchStart = foldedSrc.origStart()[i];
				int origMatchEnd = foldedSrc.origEnd()[i + findLen - 1];
				if (afterBuilder == null) {
					afterBuilder = new StringBuilder(before.length() + 16);
					beforeSpans = new ArrayList<>(2);
					afterSpans = new ArrayList<>(2);
				}
				afterBuilder.append(before, lastCopyOrig, origMatchStart);
				beforeSpans.add(new Span(origMatchStart, origMatchEnd));
				int afterStart = afterBuilder.length();
				afterBuilder.append(replaceText);
				int afterEnd = afterBuilder.length();
				if (afterEnd > afterStart) {
					afterSpans.add(new Span(afterStart, afterEnd));
				}
				count++;
				lastCopyOrig = origMatchEnd;
				i += findLen;
			} else {
				i++;
			}
		}

		if (count == 0) {
			return null;
		}
		afterBuilder.append(before, lastCopyOrig, before.length());
		return new MatchPreview(
				key,
				before,
				afterBuilder.toString(),
				count,
				Collections.unmodifiableList(beforeSpans),
				Collections.unmodifiableList(afterSpans)
		);
	}

	private static FoldedText foldForDiacriticInsensitive(String input, boolean caseSensitive) {
		int len = input.length();
		StringBuilder sb = new StringBuilder(len);
		int[] starts = new int[Math.max(16, len * 2)];
		int[] ends = new int[Math.max(16, len * 2)];
		int outIdx = 0;

		int i = 0;
		while (i < len) {
			int clusterStart = i;
			i += Character.charCount(input.codePointAt(i));
			while (i < len && isCombiningMark(input.charAt(i))) {
				i++;
			}
			int clusterEnd = i;

			String cluster = input.substring(clusterStart, clusterEnd);
			String decomposed = Normalizer.normalize(cluster, Normalizer.Form.NFD);
			for (int k = 0; k < decomposed.length(); k++) {
				char c = decomposed.charAt(k);
				if (isCombiningMark(c)) {
					continue;
				}
				c = foldSpecialLatin(c);
				if (!caseSensitive) {
					c = Character.toLowerCase(c);
				}
				if (outIdx >= starts.length) {
					int nextCap = starts.length * 2;
					int[] nextStarts = new int[nextCap];
					int[] nextEnds = new int[nextCap];
					System.arraycopy(starts, 0, nextStarts, 0, outIdx);
					System.arraycopy(ends, 0, nextEnds, 0, outIdx);
					starts = nextStarts;
					ends = nextEnds;
				}
				sb.append(c);
				starts[outIdx] = clusterStart;
				ends[outIdx] = clusterEnd;
				outIdx++;
			}
		}

		return new FoldedText(sb.toString(), starts, ends);
	}

	private static boolean isCombiningMark(char c) {
		int type = Character.getType(c);
		return type == Character.NON_SPACING_MARK
				|| type == Character.COMBINING_SPACING_MARK
				|| type == Character.ENCLOSING_MARK;
	}

	private static char foldSpecialLatin(char c) {
		return switch (c) {
			case 'ı' -> 'i';
			case 'İ' -> 'I';
			case 'đ' -> 'd';
			case 'Đ' -> 'D';
			case 'ł' -> 'l';
			case 'Ł' -> 'L';
			case 'ø' -> 'o';
			case 'Ø' -> 'O';
			case 'ħ' -> 'h';
			case 'Ħ' -> 'H';
			case 'ŧ' -> 't';
			case 'Ŧ' -> 'T';
			default -> c;
		};
	}

	/**
	 * Applies the selected preview changes to {@code pack} and records a single Undo/Redo batch entry.
	 * Returns the number of modified keys.
	 */
	public static int apply(List<MatchPreview> previews,
							TranslationPackManager pack,
							TranslationUndoManager undoManager,
							String findText,
							String replaceText) {
		if (previews == null || previews.isEmpty() || pack == null) {
			return 0;
		}
		List<TranslationUndoManager.EditAction> edits = new ArrayList<>(previews.size());
		for (MatchPreview item : previews) {
			if (item == null || !item.hasChange()) {
				continue;
			}
			String key = item.key();
			String current = pack.get(key);
			String nextVal = item.after();
			if (nextVal == null || nextVal.isBlank()) {
				if (current != null && !current.isEmpty()) {
					pack.remove(key);
					edits.add(new TranslationUndoManager.EditAction(key, current, null));
				}
			} else if (!nextVal.equals(current)) {
				pack.set(key, nextVal);
				edits.add(new TranslationUndoManager.EditAction(key, current, nextVal));
			}
		}
		if (edits.isEmpty()) {
			return 0;
		}
		if (undoManager != null) {
			String safeFind = findText == null ? "" : findText;
			String safeRepl = replaceText == null ? "" : replaceText;
			String desc = "Replace \"" + safeFind + "\" -> \"" + safeRepl + "\" (" + edits.size() + " keys)";
			undoManager.recordBatch(desc, edits);
		}
		return edits.size();
	}
}
