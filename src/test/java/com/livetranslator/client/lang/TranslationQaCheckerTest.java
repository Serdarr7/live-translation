package com.livetranslator.client.lang;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.*;

class TranslationQaCheckerTest {
	private static final ToIntFunction<String> SIX_PX_PER_CHAR = s -> s.length() * 6;

	@Test
	void returnsEmptyForCleanOrUntranslatedEntries() {
		assertTrue(TranslationQaChecker.checkAll("gui.done", "Done", "", SIX_PX_PER_CHAR).isEmpty());
		assertTrue(TranslationQaChecker.checkAll("gui.done", "Done", "Tamam", SIX_PX_PER_CHAR).isEmpty());
		assertTrue(TranslationQaChecker.checkAll("death.attack.mob", "%1$s was slain by %2$s",
				"%2$s, %1$s oyuncusunu öldürdü", SIX_PX_PER_CHAR).isEmpty());
		assertTrue(TranslationQaChecker.checkAll("chat.type.text", "§aHello %s§r",
				"§aMerhaba %s§r", SIX_PX_PER_CHAR).isEmpty());
	}

	@Test
	void detectsPlaceholderAndFormattingMismatches() {
		TranslationQaChecker.Issue ph = TranslationQaChecker.firstIssue(
				"death.attack.player", "%s was slain by %s", "Öldürüldü", SIX_PX_PER_CHAR);
		assertNotNull(ph);
		assertEquals(TranslationQaChecker.IssueType.PLACEHOLDER, ph.type());
		assertEquals("Placeholder", ph.shortTag());

		TranslationQaChecker.Issue fmtCount = TranslationQaChecker.firstIssue(
				"chat.warning", "§cWarning§r", "Uyarı", SIX_PX_PER_CHAR);
		assertNotNull(fmtCount);
		assertEquals(TranslationQaChecker.IssueType.FORMATTING, fmtCount.type());
		assertTrue(fmtCount.detail().contains("§"));

		TranslationQaChecker.Issue fmtCode = TranslationQaChecker.firstIssue(
				"chat.warning", "§cWarning", "§aUyarı", SIX_PX_PER_CHAR);
		assertNotNull(fmtCode);
		assertEquals(TranslationQaChecker.IssueType.FORMATTING, fmtCode.type());
		assertTrue(fmtCode.detail().contains("differ"));

		// Trailing dangling '§' without a format character must be caught
		TranslationQaChecker.Issue dangling = TranslationQaChecker.firstIssue(
				"gui.done", "Done", "Tamam§", SIX_PX_PER_CHAR);
		assertNotNull(dangling);
		assertEquals(TranslationQaChecker.IssueType.FORMATTING, dangling.type());
		assertTrue(dangling.detail().contains("dangling"));
	}

	@Test
	void detectsEdgeWhitespaceMismatches() {
		TranslationQaChecker.Issue missingTrail = TranslationQaChecker.firstIssue(
				"gui.score", "Score: ", "Skor:", SIX_PX_PER_CHAR);
		assertNotNull(missingTrail);
		assertEquals(TranslationQaChecker.IssueType.WHITESPACE, missingTrail.type());
		assertTrue(missingTrail.detail().contains("Missing trailing"));

		TranslationQaChecker.Issue extraLead = TranslationQaChecker.firstIssue(
				"gui.done", "Done", " Tamam", SIX_PX_PER_CHAR);
		assertNotNull(extraLead);
		assertEquals(TranslationQaChecker.IssueType.WHITESPACE, extraLead.type());
		assertTrue(extraLead.detail().contains("Extra leading"));
	}

	@Test
	void detectsIdenticalTextToEnglishWhileIgnoringSymbolsAndNumerals() {
		TranslationQaChecker.Issue same = TranslationQaChecker.firstIssue(
				"block.minecraft.stone", "Stone", "Stone", SIX_PX_PER_CHAR);
		assertNotNull(same);
		assertEquals(TranslationQaChecker.IssueType.IDENTICAL, same.type());
		assertEquals("Same as EN", same.shortTag());

		// Avoid false positives on Roman numerals, symbols, numbers, placeholders, F-keys, and universal terms
		assertNull(TranslationQaChecker.firstIssue("enchantment.level.4", "IV", "IV", SIX_PX_PER_CHAR));
		assertNull(TranslationQaChecker.firstIssue("key.keyboard.f5", "F5", "F5", SIX_PX_PER_CHAR));
		assertNull(TranslationQaChecker.firstIssue("options.percent_value", "%s%%", "%s%%", SIX_PX_PER_CHAR));
		assertNull(TranslationQaChecker.firstIssue("gui.x", "X", "X", SIX_PX_PER_CHAR));
		assertNull(TranslationQaChecker.firstIssue("options.fov", "FOV", "FOV", SIX_PX_PER_CHAR));
		assertNull(TranslationQaChecker.firstIssue("options.fps", "FPS", "FPS", SIX_PX_PER_CHAR));
		assertNull(TranslationQaChecker.firstIssue("block.minecraft.tnt", "TNT", "TNT", SIX_PX_PER_CHAR));
		assertNull(TranslationQaChecker.firstIssue("gui.ok", "OK", "OK", SIX_PX_PER_CHAR));
		assertNull(TranslationQaChecker.firstIssue("menu.title", "Minecraft", "Minecraft", SIX_PX_PER_CHAR));

		// Per-key ignore suppresses "Same as EN" while preserving other checks
		assertNull(TranslationQaChecker.firstIssue("entity.minecraft.creeper", "Creeper", "Creeper",
				SIX_PX_PER_CHAR, Set.of("entity.minecraft.creeper")));
		assertNotNull(TranslationQaChecker.firstIssue("entity.minecraft.creeper", "Creeper %s", "Creeper",
				SIX_PX_PER_CHAR, Set.of("entity.minecraft.creeper")));
	}

	@Test
	void detectsExcessivelyWideGuiTextWithoutSpammingLongDescriptions() {
		TranslationQaChecker.Issue wideBtn = TranslationQaChecker.firstIssue(
				"gui.done", "Done", "Tamamlandı ve Tüm Ayarlar Kaydedildi", SIX_PX_PER_CHAR);
		assertNotNull(wideBtn);
		assertEquals(TranslationQaChecker.IssueType.WIDTH, wideBtn.type());
		assertEquals("Too wide", wideBtn.shortTag());

		// Long advancement description should not trigger GUI button width overflow
		String longEn = "Collect every single type of tropical fish across all warm ocean biomes in the world";
		String longTr = longEn + " ve tüm bunları tek bir kova içerisinde güvenle saklayıp başarıma ulaş";
		List<TranslationQaChecker.Issue> issues = TranslationQaChecker.checkAll(
				"advancements.husbandry.fish.description", longEn, longTr, SIX_PX_PER_CHAR);
		assertTrue(issues.stream().noneMatch(i -> i.type() == TranslationQaChecker.IssueType.WIDTH));
	}
}
