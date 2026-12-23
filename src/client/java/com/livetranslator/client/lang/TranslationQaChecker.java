package com.livetranslator.client.lang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

/**
 * Automated QA checks for translated entries used by Browser's "Filter: Issues" and quick-jump.
 * Detects placeholder mismatches, formatting code (§) mismatches, leading/trailing whitespace
 * mismatches, excessively wide GUI/button text, and text left identical to English.
 */
public final class TranslationQaChecker {
	public enum IssueType {
		PLACEHOLDER("Placeholder", 0xFFFF6E6E, 0xFF3E181E, true),
		FORMATTING("§ Format", 0xFFFF8A80, 0xFF3B1E24, true),
		WHITESPACE("Whitespace", 0xFFFFD54F, 0xFF382F18, false),
		WIDTH("Too wide", 0xFFFFB74D, 0xFF3A2818, false),
		IDENTICAL("Same as EN", 0xFF8FD3FF, 0xFF1A2D42, false);

		private final String shortTag;
		private final int fgColor;
		private final int bgColor;
		private final boolean critical;

		IssueType(String shortTag, int fgColor, int bgColor, boolean critical) {
			this.shortTag = shortTag;
			this.fgColor = fgColor;
			this.bgColor = bgColor;
			this.critical = critical;
		}

		public String shortTag() {
			return shortTag;
		}

		public int fgColor() {
			return fgColor;
		}

		public int bgColor() {
			return bgColor;
		}

		public boolean isCritical() {
			return critical;
		}
	}

	public record Issue(IssueType type, String shortTag, String detail) {
		public boolean isCritical() {
			return type.isCritical();
		}
	}

	private static final Pattern ROMAN_NUMERAL = Pattern.compile("^[IVXLCDM]+$");
	private static final Pattern FUNCTION_KEY = Pattern.compile("^F\\d{1,2}$");

	/**
	 * Universal technical acronyms, units, hardware keys, and brand terms that are legitimately
	 * kept identical to English in most languages and should not spam "Same as EN" QA warnings.
	 */
	private static final Set<String> UNIVERSAL_IDENTICAL_TERMS = Set.of(
			"ok", "fps", "fov", "gui", "hud", "lan", "url", "ip", "id",
			"tnt", "xp", "hp", "rgb", "hdr", "midi", "dpi", "usb",
			"ram", "cpu", "gpu", "ssd", "xyz",
			"hz", "khz", "ms", "kb", "mb", "gb", "tb",
			"minecraft", "realms", "mojang", "opengl", "java", "xbox",
			"ctrl", "alt"
	);

	private static final String[] UI_KEY_PREFIXES = {
			"gui.",
			"menu.",
			"options.",
			"selectWorld.",
			"selectServer.",
			"multiplayer.",
			"controls.",
			"key.",
			"addServer.",
			"createWorld.",
			"mco.",
			"lanServer.",
			"connect.",
			"disconnect.",
			"title.",
			"narrator.",
			"soundCategory.",
			"gameMode.",
			"difficulty.",
			"container.",
			"inventory.",
			"merchant.",
			"spectatorMenu.",
			"structure_block.",
			"jigsaw_block.",
			"commandBlock.",
			"advMode.",
			"sign.",
			"book."
	};

	private TranslationQaChecker() {
	}

	/**
	 * Returns all QA issues found for a translated entry, ordered by severity.
	 * Returns an empty list if untranslated or if no issues are detected.
	 */
	public static List<Issue> checkAll(String key, String english, String translation,
									   ToIntFunction<String> widthMeasurer) {
		return checkAll(key, english, translation, widthMeasurer, null);
	}

	/**
	 * Returns all QA issues found for a translated entry, ordered by severity.
	 * Keys present in {@code ignoredIdenticalKeys} suppress the "Same as EN" check.
	 */
	public static List<Issue> checkAll(String key, String english, String translation,
									   ToIntFunction<String> widthMeasurer,
									   Set<String> ignoredIdenticalKeys) {
		if (translation == null || translation.isBlank()) {
			return Collections.emptyList();
		}
		String en = english == null ? "" : english;
		List<Issue> issues = new ArrayList<>(2);

		// 1. Placeholder mismatches (%s, %1$s, %d, etc.)
		String placeholderWarn = PlaceholderChecker.check(en, translation);
		if (placeholderWarn != null) {
			issues.add(new Issue(IssueType.PLACEHOLDER, IssueType.PLACEHOLDER.shortTag(), placeholderWarn));
		}

		// 2. Formatting code (§) mismatches (count, code set, or trailing dangling §)
		String fmtWarn = checkFormattingCodes(en, translation);
		if (fmtWarn != null) {
			issues.add(new Issue(IssueType.FORMATTING, IssueType.FORMATTING.shortTag(), fmtWarn));
		}

		// 3. Leading / trailing whitespace mismatches
		String wsWarn = checkEdgeWhitespace(en, translation);
		if (wsWarn != null) {
			issues.add(new Issue(IssueType.WHITESPACE, IssueType.WHITESPACE.shortTag(), wsWarn));
		}

		// 4. Excessively wide GUI / button text
		if (widthMeasurer != null && isWidthChecked(key, en)) {
			WidthChecker.WidthResult width = WidthChecker.check(en, translation, widthMeasurer);
			if (width.severity() == WidthChecker.Severity.OVERFLOW) {
				issues.add(new Issue(IssueType.WIDTH, IssueType.WIDTH.shortTag(),
						"Width overflow (" + width.compactLabel() + ")"));
			}
		}

		// 5. Identical text to English (en_us), unless explicitly ignored for this key
		boolean identicalIgnored = key != null && ignoredIdenticalKeys != null && ignoredIdenticalKeys.contains(key);
		if (!identicalIgnored && isIdenticalToEnglish(en, translation)) {
			issues.add(new Issue(IssueType.IDENTICAL, IssueType.IDENTICAL.shortTag(), "Identical to English"));
		}

		return issues.isEmpty() ? Collections.emptyList() : issues;
	}

	public static Issue firstIssue(String key, String english, String translation,
								   ToIntFunction<String> widthMeasurer) {
		return firstIssue(key, english, translation, widthMeasurer, null);
	}

	public static Issue firstIssue(String key, String english, String translation,
								   ToIntFunction<String> widthMeasurer,
								   Set<String> ignoredIdenticalKeys) {
		List<Issue> all = checkAll(key, english, translation, widthMeasurer, ignoredIdenticalKeys);
		return all.isEmpty() ? null : all.getFirst();
	}

	/**
	 * Fast single-pass overload for live editors that have already computed placeholder warning,
	 * width result, and identical-to-English status, avoiding redundant regex & font measurements.
	 */
	public static Issue firstIssuePrecomputed(String key, String english, String translation,
											  String placeholderWarn,
											  WidthChecker.WidthResult widthResult,
											  boolean identicalToEnglish,
											  Set<String> ignoredIdenticalKeys) {
		if (translation == null || translation.isBlank()) {
			return null;
		}
		String en = english == null ? "" : english;
		if (placeholderWarn != null) {
			return new Issue(IssueType.PLACEHOLDER, IssueType.PLACEHOLDER.shortTag(), placeholderWarn);
		}
		String fmtWarn = checkFormattingCodes(en, translation);
		if (fmtWarn != null) {
			return new Issue(IssueType.FORMATTING, IssueType.FORMATTING.shortTag(), fmtWarn);
		}
		String wsWarn = checkEdgeWhitespace(en, translation);
		if (wsWarn != null) {
			return new Issue(IssueType.WHITESPACE, IssueType.WHITESPACE.shortTag(), wsWarn);
		}
		if (widthResult != null && widthResult.severity() == WidthChecker.Severity.OVERFLOW && isWidthChecked(key, en)) {
			return new Issue(IssueType.WIDTH, IssueType.WIDTH.shortTag(),
					"Width overflow (" + widthResult.compactLabel() + ")");
		}
		boolean identicalIgnored = key != null && ignoredIdenticalKeys != null && ignoredIdenticalKeys.contains(key);
		if (!identicalIgnored && identicalToEnglish) {
			return new Issue(IssueType.IDENTICAL, IssueType.IDENTICAL.shortTag(), "Identical to English");
		}
		return null;
	}

	public static Issue firstIssue(String english, String translation, ToIntFunction<String> widthMeasurer) {
		return firstIssue(null, english, translation, widthMeasurer, null);
	}

	static String checkFormattingCodes(String english, String translation) {
		if (hasTrailingDanglingSectionSign(translation)) {
			return "Trailing dangling '§' formatting code";
		}
		List<Character> enCodes = extractFormattingCodes(english);
		List<Character> trCodes = extractFormattingCodes(translation);
		if (enCodes.size() != trCodes.size()) {
			return "Formatting (§) count mismatch (" + trCodes.size() + " vs " + enCodes.size() + ")";
		}
		if (!enCodes.isEmpty()) {
			Collections.sort(enCodes);
			Collections.sort(trCodes);
			if (!enCodes.equals(trCodes)) {
				return "Formatting (§) codes differ";
			}
		}
		return null;
	}

	private static boolean hasTrailingDanglingSectionSign(String text) {
		if (text == null || text.isEmpty() || text.indexOf('§') < 0) {
			return false;
		}
		int len = text.length();
		for (int i = 0; i < len; i++) {
			if (text.charAt(i) == '§') {
				if (i == len - 1) {
					return true;
				}
				i++; // consume valid paired format char
			}
		}
		return false;
	}

	private static List<Character> extractFormattingCodes(String text) {
		if (text == null || text.length() < 2 || text.indexOf('§') < 0) {
			return Collections.emptyList();
		}
		List<Character> codes = new ArrayList<>();
		for (int i = 0; i < text.length() - 1; i++) {
			if (text.charAt(i) == '§') {
				codes.add(Character.toLowerCase(text.charAt(i + 1)));
				i++;
			}
		}
		return codes;
	}

	static String checkEdgeWhitespace(String english, String translation) {
		if (english == null || english.isEmpty() || translation == null || translation.isEmpty()) {
			return null;
		}
		boolean enLead = Character.isWhitespace(english.charAt(0));
		boolean trLead = Character.isWhitespace(translation.charAt(0));
		boolean enTrail = Character.isWhitespace(english.charAt(english.length() - 1));
		boolean trTrail = Character.isWhitespace(translation.charAt(translation.length() - 1));

		boolean leadDiff = enLead != trLead;
		boolean trailDiff = enTrail != trTrail;
		if (!leadDiff && !trailDiff) {
			return null;
		}
		if (leadDiff && trailDiff) {
			return "Leading & trailing whitespace mismatch";
		}
		if (leadDiff) {
			return enLead ? "Missing leading space" : "Extra leading space";
		}
		return enTrail ? "Missing trailing space" : "Extra trailing space";
	}

	static boolean isWidthChecked(String key, String english) {
		if (english == null || english.isBlank()) {
			return false;
		}
		if (key == null || key.isEmpty()) {
			return true;
		}
		for (String prefix : UI_KEY_PREFIXES) {
			if (key.startsWith(prefix)) {
				return true;
			}
		}
		// Also check short single-line labels across any category
		return english.indexOf('\n') < 0 && english.length() <= 24;
	}

	public static boolean isIdenticalToEnglish(String english, String translation) {
		if (english == null || english.isBlank() || translation == null || translation.isBlank()) {
			return false;
		}
		String enTrim = english.trim();
		String trTrim = translation.trim();
		if (!enTrim.equals(trTrim)) {
			return false;
		}
		String stripped = stripPlaceholdersAndFormatting(enTrim).trim();
		if (stripped.length() < 2) {
			return false;
		}
		int letterCount = 0;
		for (int i = 0; i < stripped.length(); i++) {
			if (Character.isLetter(stripped.charAt(i))) {
				letterCount++;
			}
		}
		if (letterCount < 2) {
			return false;
		}
		if (ROMAN_NUMERAL.matcher(stripped).matches() || FUNCTION_KEY.matcher(stripped).matches()) {
			return false;
		}
		String normalizedLower = stripped.toLowerCase(Locale.ROOT);
		if (UNIVERSAL_IDENTICAL_TERMS.contains(normalizedLower)) {
			return false;
		}
		return true;
	}

	private static String stripPlaceholdersAndFormatting(String text) {
		// Remove §x formatting codes
		StringBuilder noFmt = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			if (text.charAt(i) == '§' && i + 1 < text.length()) {
				i++;
				continue;
			}
			noFmt.append(text.charAt(i));
		}
		String s = noFmt.toString();
		List<PlaceholderChecker.Span> spans = PlaceholderChecker.findSpans(s);
		if (spans.isEmpty()) {
			return s;
		}
		StringBuilder out = new StringBuilder(s.length());
		int pos = 0;
		for (PlaceholderChecker.Span span : spans) {
			if (span.start() > pos) {
				out.append(s, pos, span.start());
			}
			pos = span.end();
		}
		if (pos < s.length()) {
			out.append(s, pos, s.length());
		}
		return out.toString();
	}
}
