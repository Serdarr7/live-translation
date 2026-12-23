package com.livetranslator.client.lang;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlaceholderCheckerTest {

	@Test
	void acceptsPositionalReorderingEquivalents() {
		assertNull(PlaceholderChecker.check("%s killed %s", "%2$s was slain by %1$s"));
		assertNull(PlaceholderChecker.check("%1$s killed %2$s", "%s killed %s"));
		assertNull(PlaceholderChecker.check("%s gave %d apples to %s", "%3$s got %2$d apples from %1$s"));
		assertNull(PlaceholderChecker.check("%s: %s%%", "%2$s%% (%1$s)"));
	}

	@Test
	void detectsMissingAndExtraPlaceholders() {
		String missing = PlaceholderChecker.check("%s killed %s", "%1$s killed someone");
		assertNotNull(missing);
		assertTrue(missing.contains("Missing:"));

		String extra = PlaceholderChecker.check("Hello %s", "Hello %s %s");
		assertNotNull(extra);
		assertTrue(extra.contains("Extra:"));

		String duplicateSlot = PlaceholderChecker.check("%s and %s", "%1$s and %1$s");
		assertNotNull(duplicateSlot);
		assertTrue(duplicateSlot.contains("Missing:"));
		assertTrue(duplicateSlot.contains("Extra:"));
	}

	@Test
	void detectsTypeMismatchAtSwappedSlots() {
		String warn = PlaceholderChecker.check("%s scored %d", "%2$s scored %1$d");
		assertNotNull(warn);
		assertTrue(warn.contains("Missing:"));
		assertTrue(warn.contains("Extra:"));
	}

	@Test
	void ignoresPlainPercentagesAndEscapedPercents() {
		assertEquals(List.of(), PlaceholderChecker.extract("100% done"));
		assertEquals(List.of(), PlaceholderChecker.extract("50% off today!"));
		assertEquals(List.of(), PlaceholderChecker.extract("%100 tamamlandı"));
		assertEquals(List.of(), PlaceholderChecker.extract("Progress: 100%%"));

		assertNull(PlaceholderChecker.check("100% done", "100% finished"));
		assertNull(PlaceholderChecker.check("50% faster", "50% quicker"));
		assertNull(PlaceholderChecker.check("100%% complete", "100% complete"));
	}

	@Test
	void handlesEscapedPercentAdjacentToPlaceholder() {
		assertEquals(List.of("%s"), PlaceholderChecker.extract("%%%s"));
		assertNull(PlaceholderChecker.check("%%%s", "%1$s%%"));

		// Formatted string missing escaped %% must be flagged
		String missingEsc = PlaceholderChecker.check("%s: %s%%", "%s: %s%");
		assertNotNull(missingEsc);
		assertTrue(missingEsc.contains("%%"));

		// Invalid 0-based positional index %0$s must be flagged
		String zeroIdx = PlaceholderChecker.check("Hello %s", "Hi %0$s");
		assertNotNull(zeroIdx);
		assertTrue(zeroIdx.contains("Invalid: %0$s"));
		String zeroIdxNoSrc = PlaceholderChecker.check("Hello", "Hi %0$s");
		assertNotNull(zeroIdxNoSrc);
		assertTrue(zeroIdxNoSrc.contains("Invalid: %0$s"));
	}

	@Test
	void ignoresBlankTranslation() {
		assertNull(PlaceholderChecker.check("%s killed %s", ""));
		assertNull(PlaceholderChecker.check("%s killed %s", "   "));
		assertNull(PlaceholderChecker.check("%s killed %s", null));
	}

	@Test
	void describesPlaceholdersWithPositionalTokensAndPresence() {
		assertTrue(PlaceholderChecker.describe("Plain text 100% done", "").isEmpty());

		List<PlaceholderChecker.PlaceholderInfo> single = PlaceholderChecker.describe("Hello %s", "Hi %s");
		assertEquals(1, single.size());
		assertEquals("%s", single.getFirst().insertToken());
		assertTrue(single.getFirst().present());

		List<PlaceholderChecker.PlaceholderInfo> multi = PlaceholderChecker.describe("%s killed %s", "%2$s was hit");
		assertEquals(2, multi.size());
		assertEquals("%1$s", multi.get(0).insertToken());
		assertFalse(multi.get(0).present());
		assertEquals("%2$s", multi.get(1).insertToken());
		assertTrue(multi.get(1).present());

		List<PlaceholderChecker.Span> spans = PlaceholderChecker.findSpans("%2$s hit %1$s");
		assertEquals(2, spans.size());
		assertEquals(2, spans.get(0).index());
		assertEquals(1, spans.get(1).index());
		assertNotEquals(PlaceholderChecker.colorForSlot(1), PlaceholderChecker.colorForSlot(2));
	}
}
