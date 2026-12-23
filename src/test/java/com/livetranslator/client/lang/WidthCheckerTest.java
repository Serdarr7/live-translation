package com.livetranslator.client.lang;

import org.junit.jupiter.api.Test;

import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.*;

class WidthCheckerTest {
	// Deterministic ~6px per character width measurer (approximates Minecraft's default font)
	private static final ToIntFunction<String> SIX_PX_PER_CHAR = s -> s.length() * 6;

	@Test
	void avoidsFalseAlarmsOnShortWordsAndNormalTranslations() {
		// "On" (12px) -> "Açık" (24px): short word, no warning
		WidthChecker.WidthResult on = WidthChecker.check("On", "Açık", SIX_PX_PER_CHAR);
		assertEquals(WidthChecker.Severity.NONE, on.severity());

		// "Done" (24px) -> "Tamam" (30px): fits comfortably
		WidthChecker.WidthResult done = WidthChecker.check("Done", "Tamam", SIX_PX_PER_CHAR);
		assertEquals(WidthChecker.Severity.NONE, done.severity());
		assertEquals("30/24px", done.compactLabel());
	}

	@Test
	void flagsCautionAndOverflowForWideButtonLabels() {
		// "Done" (24px) -> "Tamamlandı" (60px): delta 36 >= 30 -> CAUTION
		WidthChecker.WidthResult caution = WidthChecker.check("Done", "Tamamlandı", SIX_PX_PER_CHAR);
		assertEquals(WidthChecker.Severity.CAUTION, caution.severity());
		assertTrue(caution.hasWarning());

		// "Done" (24px) -> "Tamamlandı ve Kaydedildi" (144px): OVERFLOW
		WidthChecker.WidthResult overflow = WidthChecker.check("Done", "Tamamlandı ve Kaydedildi", SIX_PX_PER_CHAR);
		assertEquals(WidthChecker.Severity.OVERFLOW, overflow.severity());
		assertTrue(overflow.tooltipMessage().contains("clip"));
	}

	@Test
	void measuresWidestLineForMultiLineStrings() {
		String en = "Line one here\nLine two here";
		String tr = "First translated line\nSecond line\nThird line";
		// Widest line in en = 13*6 = 78px; widest line in tr = 21*6 = 126px (not sum of all 3 lines)
		assertEquals(78, WidthChecker.maxLineWidth(en, SIX_PX_PER_CHAR));
		assertEquals(126, WidthChecker.maxLineWidth(tr, SIX_PX_PER_CHAR));
		WidthChecker.WidthResult res = WidthChecker.check(en, tr, SIX_PX_PER_CHAR);
		assertEquals(WidthChecker.Severity.CAUTION, res.severity());
	}
}
