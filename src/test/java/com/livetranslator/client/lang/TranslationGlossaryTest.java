package com.livetranslator.client.lang;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TranslationGlossaryTest {

	private final TranslationGlossary glossary = new TranslationGlossary();

	@AfterEach
	void tearDown() {
		glossary.shutdown();
	}

	@Test
	void suggestsExactMatchAcrossKeys() {
		Map<String, String> en = Map.of(
				"block.minecraft.stone", "Stone",
				"item.minecraft.stone", "Stone"
		);
		Map<String, String> tr = Map.of(
				"block.minecraft.stone", "Kamen"
		);

		glossary.rebuild(en, tr);

		TranslationGlossary.Suggestion suggestion = glossary.suggest("Stone", "");
		assertNotNull(suggestion);
		assertEquals("Kamen", suggestion.text());
		assertTrue(suggestion.exactMatch());
		assertEquals("exact", suggestion.badge());
	}

	@Test
	void learnsTermsFromPairsAndComposesSuggestions() {
		Map<String, String> en = Map.of(
				"block.minecraft.oak_planks", "Oak Planks",
				"block.minecraft.birch_planks", "Birch Planks",
				"block.minecraft.oak_stairs", "Oak Stairs",
				"block.minecraft.birch_stairs", "Birch Stairs"
		);
		Map<String, String> tr = Map.of(
				"block.minecraft.oak_planks", "Mese Tahta",
				"block.minecraft.birch_planks", "Hus Tahta",
				"block.minecraft.oak_stairs", "Mese Merdiven"
		);

		glossary.rebuild(en, tr);
		assertTrue(glossary.getLearnedTermCount() >= 3);

		TranslationGlossary.Suggestion suggestion = glossary.suggest("Birch Stairs", "");
		assertNotNull(suggestion);
		assertEquals("Hus Merdiven", suggestion.text());
		assertTrue(suggestion.exactMatch());
	}

	@Test
	void learnsReversedWordOrderTemplatesForFrenchAndTurkish() {
		// French: "* Planks" -> "Planches de *"
		Map<String, String> enFr = Map.of(
				"block.minecraft.oak_planks", "Oak Planks",
				"block.minecraft.birch_planks", "Birch Planks",
				"block.minecraft.spruce_planks", "Spruce Planks"
		);
		Map<String, String> trFr = Map.of(
				"block.minecraft.oak_planks", "Planches de chêne",
				"block.minecraft.birch_planks", "Planches de bouleau"
		);

		glossary.rebuild(enFr, trFr);
		assertTrue(glossary.getLearnedTemplateCount() >= 1);

		// Even before "Spruce" is translated, template respects French word order
		TranslationGlossary.Suggestion partial = glossary.suggest("Spruce Planks", "");
		assertNotNull(partial);
		assertEquals("Planches de Spruce", partial.text());
		assertFalse(partial.exactMatch());

		// Once "Spruce" is translated, template fills and lowercases the mid-sentence slot
		Map<String, String> enFr2 = Map.of(
				"block.minecraft.oak_planks", "Oak Planks",
				"block.minecraft.birch_planks", "Birch Planks",
				"item.minecraft.spruce", "Spruce"
		);
		Map<String, String> trFr2 = Map.of(
				"block.minecraft.oak_planks", "Planches de chêne",
				"block.minecraft.birch_planks", "Planches de bouleau",
				"item.minecraft.spruce", "Épicéa"
		);
		glossary.rebuild(enFr2, trFr2);

		TranslationGlossary.Suggestion fullFr = glossary.suggest("Spruce Planks", "");
		assertNotNull(fullFr);
		assertEquals("Planches de épicéa", fullFr.text());
		assertTrue(fullFr.exactMatch());

		// Turkish: "Block of *" -> "* Bloğu"
		Map<String, String> enTr = Map.of(
				"block.minecraft.iron_block", "Block of Iron",
				"block.minecraft.gold_block", "Block of Gold",
				"item.minecraft.diamond", "Diamond"
		);
		Map<String, String> trTr = Map.of(
				"block.minecraft.iron_block", "Demir Bloğu",
				"block.minecraft.gold_block", "Altın Bloğu",
				"item.minecraft.diamond", "Elmas"
		);
		glossary.rebuild(enTr, trTr);

		TranslationGlossary.Suggestion fullTr = glossary.suggest("Block of Diamond", "");
		assertNotNull(fullTr);
		assertEquals("Elmas Bloğu", fullTr.text());
		assertTrue(fullTr.exactMatch());
	}

	@Test
	void learnsInfixTemplatesWithPrefixAndSuffix() {
		Map<String, String> en = Map.of(
				"block.minecraft.polished_andesite_stairs", "Polished Andesite Stairs",
				"block.minecraft.polished_diorite_stairs", "Polished Diorite Stairs",
				"block.minecraft.granite", "Granite"
		);
		Map<String, String> tr = Map.of(
				"block.minecraft.polished_andesite_stairs", "Escaliers en andésite poli",
				"block.minecraft.polished_diorite_stairs", "Escaliers en diorite poli",
				"block.minecraft.granite", "Granit"
		);

		glossary.rebuild(en, tr);

		TranslationGlossary.Suggestion suggestion = glossary.suggest("Polished Granite Stairs", "");
		assertNotNull(suggestion);
		assertEquals("Escaliers en granit poli", suggestion.text());
		assertTrue(suggestion.exactMatch());
	}

	@Test
	void learnsCrossPositionInflectedStemsAcrossEntries() {
		Map<String, String> en = Map.of(
				"block.minecraft.diamond_block", "Block of Diamond",
				"block.minecraft.coal_block", "Block of Coal",
				"block.minecraft.gold_ore", "Gold Ore",
				"block.minecraft.raw_gold_block", "Block of Raw Gold"
		);
		Map<String, String> tr = Map.of(
				"block.minecraft.diamond_block", "Blokê Almast",
				"block.minecraft.coal_block", "Blokê Xil",
				"block.minecraft.gold_ore", "Cewherê Zerrn",
				"block.minecraft.raw_gold_block", "Blokê Zerrndo Xam"
		);

		glossary.rebuild(en, tr);

		TranslationGlossary.Suggestion suggestion = glossary.suggest("Block of Gold", "");
		assertNotNull(suggestion);
		assertEquals("Blokê Zerrn", suggestion.text());
		assertTrue(suggestion.exactMatch());
	}

	@Test
	void stripsAndPreservesAttachedPunctuation() {
		Map<String, String> en = Map.of(
				"block.minecraft.stone", "Stone",
				"block.minecraft.dirt", "Dirt",
				"menu.options", "Options:",
				"gui.active", "Active"
		);
		Map<String, String> tr = Map.of(
				"block.minecraft.stone", "Taş",
				"block.minecraft.dirt", "Toprak",
				"menu.options", "Ayarlar:",
				"gui.active", "Aktif"
		);

		glossary.rebuild(en, tr);

		TranslationGlossary.Suggestion comma = glossary.suggest("Stone, Dirt", "");
		assertNotNull(comma);
		assertEquals("Taş, Toprak", comma.text());
		assertTrue(comma.exactMatch());

		TranslationGlossary.Suggestion colon = glossary.suggest("Stone:", "");
		assertNotNull(colon);
		assertEquals("Taş:", colon.text());

		TranslationGlossary.Suggestion parens = glossary.suggest("Stone (Active)", "");
		assertNotNull(parens);
		assertEquals("Taş (Aktif)", parens.text());

		TranslationGlossary.Suggestion wrapped = glossary.suggest("(Options)", "");
		assertNotNull(wrapped);
		assertEquals("(Ayarlar)", wrapped.text());
	}

	@Test
	void pinnedTermsOverrideAutomaticVotesAndWorkInsideTemplates() {
		Map<String, String> en = Map.of(
				"item.minecraft.redstone", "Redstone",
				"block.minecraft.iron_block", "Block of Iron",
				"block.minecraft.gold_block", "Block of Gold",
				"block.minecraft.redstone_ore", "Redstone Ore",
				"block.minecraft.iron_ore", "Iron Ore"
		);
		Map<String, String> tr = Map.of(
				"item.minecraft.redstone", "Kırmızıtaş",
				"block.minecraft.iron_block", "Demir Bloğu",
				"block.minecraft.gold_block", "Altın Bloğu",
				"block.minecraft.redstone_ore", "Kırmızıtaş Cevheri",
				"block.minecraft.iron_ore", "Demir Cevheri"
		);

		glossary.rebuild(en, tr, Map.of("Redstone", "Kızıltaş"));
		assertEquals(1, glossary.getPinnedTermCount());

		// Pinned overrides exact match
		TranslationGlossary.Suggestion exact = glossary.suggest("Redstone", "");
		assertNotNull(exact);
		assertEquals("Kızıltaş", exact.text());

		// Pinned overrides automatic votes inside learned template
		TranslationGlossary.Suggestion templated = glossary.suggest("Block of Redstone", "");
		assertNotNull(templated);
		assertEquals("Kızıltaş Bloğu", templated.text());
		assertTrue(templated.exactMatch());

		// Updating pinned terms immediately takes effect
		glossary.setPinnedTerms(Map.of("Redstone", "Altaş"));
		TranslationGlossary.Suggestion updated = glossary.suggest("Block of Redstone", "");
		assertNotNull(updated);
		assertEquals("Altaş Bloğu", updated.text());
	}

	@Test
	void skipsStringsWithPlaceholdersOrNewlines() {
		Map<String, String> en = Map.of("k1", "Hello %s", "k2", "Line 1\nLine 2");
		Map<String, String> tr = Map.of("k1", "Merhaba %s", "k2", "Satir 1\nSatir 2");

		glossary.rebuild(en, tr);

		assertNull(glossary.suggest("Hello %s", ""));
		assertNull(glossary.suggest("Line 1\nLine 2", ""));
	}

	@Test
	void returnsNullWhenCurrentTargetAlreadyMatchesSuggestion() {
		Map<String, String> en = Map.of("block.minecraft.dirt", "Dirt");
		Map<String, String> tr = Map.of("block.minecraft.dirt", "Toprak");

		glossary.rebuild(en, tr);

		assertNull(glossary.suggest("Dirt", "Toprak"));
		assertNull(glossary.suggest("Dirt", "toprak"));
	}

	@Test
	void producesDeterministicSuggestionsOnTiedVotesRegardlessOfMapOrder() {
		Map<String, String> en = Map.of(
				"k1", "Stone",
				"k2", "Stone"
		);
		java.util.LinkedHashMap<String, String> trA = new java.util.LinkedHashMap<>();
		trA.put("k1", "Zeta");
		trA.put("k2", "Alpha");

		java.util.LinkedHashMap<String, String> trB = new java.util.LinkedHashMap<>();
		trB.put("k2", "Alpha");
		trB.put("k1", "Zeta");

		glossary.rebuild(en, trA);
		TranslationGlossary.Suggestion sA = glossary.suggest("Stone", "");
		glossary.rebuild(en, trB);
		TranslationGlossary.Suggestion sB = glossary.suggest("Stone", "");

		assertNotNull(sA);
		assertNotNull(sB);
		assertEquals("Alpha", sA.text());
		assertEquals(sA.text(), sB.text());
	}
}
