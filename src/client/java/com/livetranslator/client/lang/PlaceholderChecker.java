package com.livetranslator.client.lang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks that format placeholders (%s, %1$s, %d, etc.) match between
 * the source English string and the user's translation.
 */
public final class PlaceholderChecker {
	private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile(
			"%%|%(?:(\\d+)\\$)?([-+#0,(]*(?:\\d+)?(?:\\.\\d+)?[bBhHsScCdoxXeEfgGaA])"
	);

	private static final int[] SLOT_COLORS = {
			0xFF55D6FF, // #1 Sky Blue
			0xFFFFB74D, // #2 Warm Amber
			0xFFE091FF, // #3 Soft Violet
			0xFF7CE8B5, // #4 Mint Green
			0xFFFF8A80  // #5 Coral
	};

	private record Spec(int index, String format, String raw, int start, int end) {
	}

	public record PlaceholderInfo(int index, String insertToken, String rawToken, boolean present) {
	}

	public record Span(int start, int end, int index) {
	}

	private PlaceholderChecker() {
	}

	/**
	 * Returns a consistent ARGB highlight color for a 1-based placeholder slot index.
	 */
	public static int colorForSlot(int index) {
		int i = Math.max(0, index - 1);
		return SLOT_COLORS[i % SLOT_COLORS.length];
	}

	/**
	 * Returns the character spans and resolved 1-based slot indices for all placeholders in {@code text}.
	 */
	public static List<Span> findSpans(String text) {
		List<Spec> specs = extractSpecs(text);
		if (specs.isEmpty()) {
			return Collections.emptyList();
		}
		List<Span> spans = new ArrayList<>(specs.size());
		for (Spec s : specs) {
			spans.add(new Span(s.start(), s.end(), s.index()));
		}
		return spans;
	}

	/**
	 * Describes every placeholder in {@code source} along with whether it is already present in
	 * {@code translation}. When there are 2+ placeholders, {@code insertToken} uses explicit
	 * positional numbering (e.g. %1$s, %2$s) so translators can click chips in any word order.
	 */
	public static List<PlaceholderInfo> describe(String source, String translation) {
		List<Spec> src = extractSpecs(source);
		if (src.isEmpty()) {
			return Collections.emptyList();
		}
		List<Spec> dstRemaining = new ArrayList<>(extractSpecs(translation));
		boolean usePositional = src.size() > 1;
		List<PlaceholderInfo> out = new ArrayList<>(src.size());
		for (Spec s : src) {
			boolean matched = false;
			for (int i = 0; i < dstRemaining.size(); i++) {
				Spec d = dstRemaining.get(i);
				if (d.index() == s.index() && d.format().equals(s.format())) {
					dstRemaining.remove(i);
					matched = true;
					break;
				}
			}
			String insertToken = usePositional
					? ("%" + s.index() + "$" + s.format())
					: s.raw();
			out.add(new PlaceholderInfo(s.index(), insertToken, s.raw(), matched));
		}
		return out;
	}

	public static List<String> extract(String text) {
		List<Spec> specs = extractSpecs(text);
		if (specs.isEmpty()) {
			return Collections.emptyList();
		}
		List<String> found = new ArrayList<>(specs.size());
		for (Spec spec : specs) {
			found.add(spec.raw());
		}
		return found;
	}

	private static List<Spec> extractSpecs(String text) {
		if (text == null || text.isEmpty() || text.indexOf('%') < 0) {
			return Collections.emptyList();
		}
		List<Spec> found = new ArrayList<>();
		Matcher matcher = PLACEHOLDER_PATTERN.matcher(text);
		int implicitIndex = 0;
		while (matcher.find()) {
			String raw = matcher.group();
			if ("%%".equals(raw)) {
				continue;
			}
			String explicitIdx = matcher.group(1);
			String format = matcher.group(2);
			int argIndex;
			if (explicitIdx != null) {
				try {
					argIndex = Integer.parseInt(explicitIdx);
				} catch (NumberFormatException e) {
					argIndex = ++implicitIndex;
				}
			} else {
				argIndex = ++implicitIndex;
			}
			found.add(new Spec(argIndex, format, raw, matcher.start(), matcher.end()));
		}
		return found;
	}

	private static int countEscapedPercents(String text) {
		if (text == null || text.length() < 2 || text.indexOf('%') < 0) {
			return 0;
		}
		int count = 0;
		Matcher matcher = PLACEHOLDER_PATTERN.matcher(text);
		while (matcher.find()) {
			if ("%%".equals(matcher.group())) {
				count++;
			}
		}
		return count;
	}

	/**
	 * Returns a warning message if placeholders differ, or null when OK.
	 * Treats positional equivalents (e.g. "%s, %s" vs "%2$s, %1$s") as valid.
	 * Flags invalid 0-based indices (e.g. "%0$s") and escaped "%%" mismatches in formatted strings.
	 */
	public static String check(String source, String translation) {
		if (translation == null || translation.isBlank()) {
			return null;
		}
		List<Spec> src = extractSpecs(source);
		List<Spec> dst = extractSpecs(translation);
		if (src.isEmpty() && dst.isEmpty()) {
			return null;
		}
		List<Spec> missing = new ArrayList<>(src);
		List<Spec> extra = new ArrayList<>();
		List<Spec> invalid = new ArrayList<>();
		for (Spec token : dst) {
			if (token.index() <= 0) {
				invalid.add(token);
				continue;
			}
			int matchIdx = -1;
			for (int i = 0; i < missing.size(); i++) {
				Spec candidate = missing.get(i);
				if (candidate.index() == token.index() && candidate.format().equals(token.format())) {
					matchIdx = i;
					break;
				}
			}
			if (matchIdx >= 0) {
				missing.remove(matchIdx);
			} else {
				extra.add(token);
			}
		}
		int missingEscaped = 0;
		int extraEscaped = 0;
		if (!src.isEmpty()) {
			int srcEsc = countEscapedPercents(source);
			int dstEsc = countEscapedPercents(translation);
			if (dstEsc < srcEsc) {
				missingEscaped = srcEsc - dstEsc;
			} else if (dstEsc > srcEsc) {
				extraEscaped = dstEsc - srcEsc;
			}
		}
		if (missing.isEmpty() && extra.isEmpty() && invalid.isEmpty() && missingEscaped == 0 && extraEscaped == 0) {
			return null;
		}
		StringBuilder msg = new StringBuilder();
		if (!invalid.isEmpty()) {
			List<String> rawInvalid = new ArrayList<>(invalid.size());
			for (Spec spec : invalid) {
				rawInvalid.add(spec.raw());
			}
			msg.append("Invalid: ").append(String.join(", ", rawInvalid));
		}
		if (!missing.isEmpty() || missingEscaped > 0) {
			if (!msg.isEmpty()) {
				msg.append(" | ");
			}
			List<String> rawMissing = new ArrayList<>(missing.size() + missingEscaped);
			for (Spec spec : missing) {
				rawMissing.add(spec.raw());
			}
			for (int i = 0; i < missingEscaped; i++) {
				rawMissing.add("%%");
			}
			msg.append("Missing: ").append(String.join(", ", rawMissing));
		}
		if (!extra.isEmpty() || extraEscaped > 0) {
			if (!msg.isEmpty()) {
				msg.append(" | ");
			}
			List<String> rawExtra = new ArrayList<>(extra.size() + extraEscaped);
			for (Spec spec : extra) {
				rawExtra.add(spec.raw());
			}
			for (int i = 0; i < extraEscaped; i++) {
				rawExtra.add("%%");
			}
			msg.append("Extra: ").append(String.join(", ", rawExtra));
		}
		return msg.toString();
	}
}
