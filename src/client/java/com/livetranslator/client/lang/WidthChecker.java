package com.livetranslator.client.lang;

import java.util.Locale;
import java.util.function.ToIntFunction;

/**
 * Compares rendered pixel width of a translation against English (en_us) so translators can spot
 * labels that may clip on Minecraft buttons, and provides fast per-key QA issue detection.
 */
public final class WidthChecker {
	public enum Severity {
		NONE,
		CAUTION,
		OVERFLOW
	}

	public record WidthResult(int englishWidth, int translationWidth, double ratio, Severity severity) {
		public static final WidthResult EMPTY = new WidthResult(0, 0, 0.0, Severity.NONE);

		public boolean hasWarning() {
			return severity != Severity.NONE;
		}

		public String compactLabel() {
			if (translationWidth <= 0 || englishWidth <= 0) {
				return "";
			}
			return translationWidth + "/" + englishWidth + "px";
		}

		public String tooltipMessage() {
			if (translationWidth <= 0 || englishWidth <= 0) {
				return "";
			}
			return switch (severity) {
				case OVERFLOW -> String.format(Locale.ROOT,
						"Wide text: %dpx vs English %dpx (%.1f×) — likely to clip on buttons",
						translationWidth, englishWidth, ratio);
				case CAUTION -> String.format(Locale.ROOT,
						"Wider than English: %dpx vs %dpx (%.1f×) — check button fit",
						translationWidth, englishWidth, ratio);
				case NONE -> String.format(Locale.ROOT,
						"Pixel width: %dpx vs English %dpx (%.1f×)",
						translationWidth, englishWidth, ratio);
			};
		}
	}

	private WidthChecker() {
	}

	/**
	 * Measures the widest individual line in {@code text}, splitting on newline characters.
	 */
	public static int maxLineWidth(String text, ToIntFunction<String> widthMeasurer) {
		if (text == null || text.isEmpty() || widthMeasurer == null) {
			return 0;
		}
		int max = 0;
		int start = 0;
		int len = text.length();
		for (int i = 0; i <= len; i++) {
			if (i == len || text.charAt(i) == '\n') {
				if (i > start) {
					int w = widthMeasurer.applyAsInt(text.substring(start, i));
					if (w > max) {
						max = w;
					}
				}
				start = i + 1;
			}
		}
		return max;
	}

	public static WidthResult check(String english, String translation, ToIntFunction<String> widthMeasurer) {
		if (english == null || english.isBlank() || translation == null || translation.isBlank() || widthMeasurer == null) {
			return WidthResult.EMPTY;
		}
		int enW = maxLineWidth(english, widthMeasurer);
		int trW = maxLineWidth(translation, widthMeasurer);
		return check(enW, trW);
	}

	/**
	 * Evaluates pixel-width overflow severity.
	 * Avoids false alarms on very short words (e.g. "On" -> "Açık") while catching labels
	 * that grow substantially wider than English and risk button clipping.
	 */
	public static WidthResult check(int englishWidth, int translationWidth) {
		if (englishWidth <= 0 || translationWidth <= 0) {
			return WidthResult.EMPTY;
		}
		double ratio = translationWidth / (double) englishWidth;
		int delta = translationWidth - englishWidth;
		Severity severity;
		if ((translationWidth > 140 && ratio >= 1.5 && delta >= 35)
				|| (englishWidth <= 90 && translationWidth >= 90 && ratio >= 1.8 && delta >= 35)
				|| (ratio >= 2.2 && delta >= 45)) {
			severity = Severity.OVERFLOW;
		} else if ((ratio >= 1.35 && delta >= 22)
				|| (englishWidth <= 60 && delta >= 30)) {
			severity = Severity.CAUTION;
		} else {
			severity = Severity.NONE;
		}
		return new WidthResult(englishWidth, translationWidth, ratio, severity);
	}
}
