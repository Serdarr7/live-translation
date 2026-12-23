package com.livetranslator.client.lang;

import com.livetranslator.client.config.TranslatorConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TranslationFindReplaceTest {

	@Test
	void previewsCaseInsensitiveAndCaseSensitiveMatchesWithSpans() {
		Map<String, String> translations = Map.of(
				"block.minecraft.redstone_ore", "Kırmızıtaş Cevheri",
				"block.minecraft.redstone_block", "KIRMIZITAŞ Bloğu",
				"item.minecraft.redstone_dust", "kırmızıtaş ve kırmızıtaş tozu",
				"block.minecraft.stone", "Taş"
		);

		List<TranslationFindReplace.MatchPreview> insensitive = TranslationFindReplace.preview(
				translations, "kırmızıtaş", "Kızıltaş", false);
		assertEquals(3, insensitive.size());

		TranslationFindReplace.MatchPreview dust = insensitive.stream()
				.filter(m -> m.key().equals("item.minecraft.redstone_dust"))
				.findFirst()
				.orElseThrow();
		assertEquals(2, dust.occurrences());
		assertEquals("Kızıltaş ve Kızıltaş tozu", dust.after());
		assertEquals(2, dust.beforeSpans().size());
		assertEquals(2, dust.afterSpans().size());

		List<TranslationFindReplace.MatchPreview> sensitive = TranslationFindReplace.preview(
				translations, "Kırmızıtaş", "Kızıltaş", true);
		assertEquals(1, sensitive.size());
		assertEquals("block.minecraft.redstone_ore", sensitive.getFirst().key());
		assertEquals("Kızıltaş Cevheri", sensitive.getFirst().after());
	}

	@Test
	void treatsSpecialRegexCharactersLiterally() {
		Map<String, String> translations = Map.of(
				"msg.price", "Cost: ($100.00) [%s]"
		);

		List<TranslationFindReplace.MatchPreview> matches = TranslationFindReplace.preview(
				translations, "($100.00)", "(€90.00)", true);
		assertEquals(1, matches.size());
		assertEquals("Cost: (€90.00) [%s]", matches.getFirst().after());
	}

	@Test
	void supportsDiacriticInsensitiveAndDiacriticSensitiveMatching() {
		Map<String, String> translations = Map.of(
				"block.minecraft.diamond_block", "Blokê Almast",
				"block.minecraft.coal_block", "Bloke\u0302 Xil",
				"block.minecraft.redstone_ore", "Kırmızıtaş Cevheri"
		);

		// matchDiacritics = false, caseSensitive = false
		List<TranslationFindReplace.MatchPreview> loose = TranslationFindReplace.preview(
				translations, "bloke", "Bloka", false, false);
		assertEquals(2, loose.size());
		assertEquals("Bloka Almast", loose.stream()
				.filter(m -> m.key().equals("block.minecraft.diamond_block"))
				.findFirst().orElseThrow().after());
		// Decomposed "Bloke\u0302" replaces the combining circumflex cleanly without dangling marks
		assertEquals("Bloka Xil", loose.stream()
				.filter(m -> m.key().equals("block.minecraft.coal_block"))
				.findFirst().orElseThrow().after());

		// Turkish dotless ı and ş fold cleanly when matchDiacritics = false
		List<TranslationFindReplace.MatchPreview> turkish = TranslationFindReplace.preview(
				translations, "kirmizitas", "Kızıltaş", false, false);
		assertEquals(1, turkish.size());
		assertEquals("Kızıltaş Cevheri", turkish.getFirst().after());

		// caseSensitive = true, matchDiacritics = false
		assertEquals(2, TranslationFindReplace.preview(translations, "Bloke", "Bloka", true, false).size());
		assertEquals(0, TranslationFindReplace.preview(translations, "bloke", "Bloka", true, false).size());

		// matchDiacritics = true requires exact diacritic characters
		assertEquals(0, TranslationFindReplace.preview(translations, "bloke", "Bloka", false, true).size());
		assertEquals(1, TranslationFindReplace.preview(translations, "blokê", "Bloka", false, true).size());

		// Case: OFF + Accents: ON preserves dotted vs dotless Turkish I distinction (i != ı, I != İ)
		Map<String, String> turkishCases = Map.of(
				"k.dotless_lower", "kırmızı",
				"k.dotted_upper", "İnek",
				"k.ascii_upper", "Irmak"
		);
		assertEquals(0, TranslationFindReplace.preview(turkishCases, "kirmizi", "X", false, true).size());
		assertEquals(1, TranslationFindReplace.preview(turkishCases, "inek", "X", false, true).size());
		assertEquals(0, TranslationFindReplace.preview(turkishCases, "Inek", "X", false, true).size());
		assertEquals(0, TranslationFindReplace.preview(turkishCases, "İrmak", "X", false, true).size());
		assertEquals(1, TranslationFindReplace.preview(turkishCases, "ırmak", "X", false, true).size());

		// Supplementary-plane surrogate pairs (emoji) are preserved cleanly during diacritic folding
		Map<String, String> withEmoji = Map.of("msg.emoji", "🔥 Blokê");
		List<TranslationFindReplace.MatchPreview> emojiMatches = TranslationFindReplace.preview(
				withEmoji, "bloke", "Bloka", false, false);
		assertEquals(1, emojiMatches.size());
		assertEquals("🔥 Bloka", emojiMatches.getFirst().after());
	}

	@Test
	void appliesBatchReplacementWithSingleStepUndoAndRedo(@TempDir Path tempDir) {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Replace-Pack", "tr_custom", "Turkish Custom", "TR", false, List.of("en_us"));

		TranslationPackManager pack = new TranslationPackManager(tempDir, cfg);
		TranslationUndoManager undo = new TranslationUndoManager();
		try {
			pack.load(true);
			pack.set("block.minecraft.redstone_ore", "Kırmızıtaş Cevheri");
			pack.set("block.minecraft.redstone_lamp", "Kırmızıtaş Lambası");
			pack.set("block.minecraft.stone", "Taş");

			List<TranslationFindReplace.MatchPreview> previews = TranslationFindReplace.preview(
					pack.all(), "Kırmızıtaş", "Kızıltaş", false);
			assertEquals(2, previews.size());

			int changed = TranslationFindReplace.apply(previews, pack, undo, "Kırmızıtaş", "Kızıltaş");
			assertEquals(2, changed);
			assertEquals("Kızıltaş Cevheri", pack.get("block.minecraft.redstone_ore"));
			assertEquals("Kızıltaş Lambası", pack.get("block.minecraft.redstone_lamp"));
			assertEquals("Taş", pack.get("block.minecraft.stone"));
			assertEquals(1, undo.undoCount());

			// Single Undo reverts all replaced keys at once
			TranslationUndoManager.UndoEntry undone = undo.undo(pack);
			assertNotNull(undone);
			assertEquals("Kırmızıtaş Cevheri", pack.get("block.minecraft.redstone_ore"));
			assertEquals("Kırmızıtaş Lambası", pack.get("block.minecraft.redstone_lamp"));

			// Single Redo reapplies all replaced keys at once
			TranslationUndoManager.UndoEntry redone = undo.redo(pack);
			assertNotNull(redone);
			assertEquals("Kızıltaş Cevheri", pack.get("block.minecraft.redstone_ore"));
			assertEquals("Kızıltaş Lambası", pack.get("block.minecraft.redstone_lamp"));
		} finally {
			pack.shutdown();
		}
	}
}
