package com.livetranslator.client.lang;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BrowserSearchHelperTest {

	@Test
	void detectsKeyIdQueriesOnlyWhenSeparatorAppearsBetweenCharacters() {
		assertFalse(BrowserSearchHelper.isKeyIdQuery("Block"));
		assertFalse(BrowserSearchHelper.isKeyIdQuery("block"));
		assertFalse(BrowserSearchHelper.isKeyIdQuery("block of gold"));
		assertFalse(BrowserSearchHelper.isKeyIdQuery("Done."));
		assertFalse(BrowserSearchHelper.isKeyIdQuery(".block"));
		assertFalse(BrowserSearchHelper.isKeyIdQuery("1.21"));

		assertTrue(BrowserSearchHelper.isKeyIdQuery("block.minecraft"));
		assertTrue(BrowserSearchHelper.isKeyIdQuery("gui.done"));
		assertTrue(BrowserSearchHelper.isKeyIdQuery("oak_planks"));
		assertTrue(BrowserSearchHelper.isKeyIdQuery("block.minecraft.banner.base.lime"));
	}

	@Test
	void ranksStartsWithAboveWordBoundaryAboveSubstring() {
		int startsWith = BrowserSearchHelper.matchRank("block of gold", "block");
		int wordBoundary = BrowserSearchHelper.matchRank("command block", "block");
		int midWord = BrowserSearchHelper.matchRank("unblock", "block");
		int none = BrowserSearchHelper.matchRank("lime banner", "block");

		assertEquals(3, startsWith);
		assertEquals(2, wordBoundary);
		assertEquals(1, midWord);
		assertEquals(0, none);
		assertTrue(startsWith > wordBoundary);
		assertTrue(wordBoundary > midWord);
	}

	@Test
	void supportsAccentInsensitiveAndAccentSensitiveSearch() {
		String qFolded = BrowserSearchHelper.foldDiacriticsLower("bloke");
		assertEquals(3, BrowserSearchHelper.matchRank("blokê almast", qFolded, false));
		assertEquals(0, BrowserSearchHelper.matchRank("blokê almast", "bloke", true));
		assertEquals(3, BrowserSearchHelper.matchRank("blokê almast", "blokê", true));

		String trFolded = BrowserSearchHelper.foldDiacriticsLower("kirmizitas");
		assertEquals(3, BrowserSearchHelper.matchRank("kırmızıtaş cevheri", trFolded, false));
		assertEquals(0, BrowserSearchHelper.matchRank("kırmızıtaş cevheri", "kirmizitas", true));
	}
}
