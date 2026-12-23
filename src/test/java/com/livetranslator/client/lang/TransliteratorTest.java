package com.livetranslator.client.lang;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TransliteratorTest {

	@Test
	void supportsBuiltinAndCustomArmenianAndPersianCodes() {
		assertTrue(Transliterator.supports("hy_am"));
		assertTrue(Transliterator.supports("hy"));
		assertTrue(Transliterator.supports("hy_west"));
		assertTrue(Transliterator.supports("hye"));
		assertTrue(Transliterator.supports("hyw_custom"));

		assertTrue(Transliterator.supports("fa_ir"));
		assertTrue(Transliterator.supports("fa"));
		assertTrue(Transliterator.supports("fa_af"));
		assertTrue(Transliterator.supports("prs"));
		assertTrue(Transliterator.supports("pes_custom"));

		assertTrue(Transliterator.supports("ru_ru"));
		assertFalse(Transliterator.supports("en_us"));
		assertFalse(Transliterator.supports(null));
	}

	@Test
	void transliteratesArmenianWithWordStartRulesAndCustomCodes() {
		assertEquals("Yerevan", Transliterator.transliterate("hy_am", "Երևան"));
		assertEquals("Yerevan", Transliterator.transliterate("hy", "Երևան"));
		assertEquals("Yerevan", Transliterator.transliterate("hy_custom", "Երևան"));
		assertEquals("Vosk", Transliterator.transliterate("hy_am", "Ոսկ"));
		assertEquals("Ur", Transliterator.transliterate("hy_am", "Ուր"));
	}

	@Test
	void transliteratesArmenianViaAutoFallback() {
		// Using an unknown/custom non-hy code still transliterates Armenian script via ScriptTransliterator
		assertEquals("Yerevan", Transliterator.transliterate("xx_custom", "Երևան"));
		assertTrue(ScriptTransliterator.containsTransliterableScript("Երևան"));
	}

	@Test
	void transliteratesPersianLexiconZwnjAndCustomCodes() {
		assertEquals("sang", Transliterator.transliterate("fa_ir", "سنگ"));
		assertEquals("sang", Transliterator.transliterate("fa_af", "سنگ"));
		assertEquals("sang", Transliterator.transliterate("prs", "سنگ"));
		assertEquals("blok-ha", Transliterator.transliterate("fa", "بلوک\u200Cها"));
	}

	@Test
	void preservesFormatSpecifiersAndColorCodes() {
		String res = Transliterator.transliterate("ru_ru", "§aПривет, %1$s! %d%%");
		assertTrue(res.startsWith("§aPrivet, %1$s! %d%%"), "Unexpected result: " + res);
		// Plain percentage followed by space + letter should not swallow the following letter as a format token
		assertEquals("100% Privet", Transliterator.transliterate("ru_ru", "100% Привет"));
	}

	@Test
	void transliteratesMultipleNonLatinScripts() {
		// Cyrillic including Chuvash Cyrillic ӑ (U+04D1)
		assertEquals("Privet", ScriptTransliterator.transliterateAuto("ru_ru", "Привет"));
		assertEquals("a", ScriptTransliterator.transliterateAuto("cv_cu", "\u04D1"));
		// Latin ă (U+0103) should remain untouched
		assertEquals("\u0103", ScriptTransliterator.transliterateAuto("ro_ro", "\u0103"));

		// Greek
		assertEquals("Athina", ScriptTransliterator.transliterateAuto("el_gr", "Αθήνα"));
		// Korean Hangul
		assertEquals("hangul", ScriptTransliterator.transliterateAuto("ko_kr", "한굴"));
		// Japanese Kana (digraph + sokuon + prolonged sound mark)
		assertEquals("shatta", ScriptTransliterator.transliterateAuto("ja_jp", "シャッタ"));
		assertEquals("kaado", ScriptTransliterator.transliterateAuto("ja_jp", "カード"));
		// Georgian
		assertEquals("tbilisi", ScriptTransliterator.transliterateAuto("ka_ge", "თბილისი"));
		// Ethiopic/Amharic including w-series (ወ = U+12C8)
		assertEquals("wa", ScriptTransliterator.transliterateAuto("am_et", "ዋ"));
		assertEquals("we", ScriptTransliterator.transliterateAuto("am_et", "ወ"));
		// Yiddish custom code
		assertEquals("voy", ScriptTransliterator.transliterateAuto("yi_custom", "וווי"));
		// Thai & Lao leading vowel reordering (เกม -> kem, ແມວ -> maev)
		assertEquals("kem", ScriptTransliterator.transliterateAuto("th_th", "เกม"));
		assertEquals("maev", ScriptTransliterator.transliterateAuto("lo_la", "ແມວ"));
	}
}
