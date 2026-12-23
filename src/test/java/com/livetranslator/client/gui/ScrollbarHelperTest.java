package com.livetranslator.client.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ScrollbarHelperTest {

	@Test
	void hiddenWhenContentFitsInViewport() {
		ScrollbarHelper sb = new ScrollbarHelper();
		sb.update(100, 20, 6, 100, 10, 10, 0);
		assertFalse(sb.isVisible());
		assertEquals(-1, sb.mouseClicked(102, 50));
		assertEquals(-1, sb.mouseDragged(70));
	}

	@Test
	void draggingThumbMovesScrollAcrossFullRangeAndClamps() {
		ScrollbarHelper sb = new ScrollbarHelper();
		sb.update(100, 20, 6, 100, 100, 20, 0);
		assertTrue(sb.isVisible());
		assertEquals(80, sb.getMaxScroll());
		assertEquals(20, sb.getThumbY());
		assertEquals(20, sb.getThumbH());

		// Grab top of thumb at y = 20
		int clickScroll = sb.mouseClicked(102, 20);
		assertEquals(0, clickScroll);
		assertTrue(sb.isDragging());

		// Drag halfway down the 80px travel -> y = 60 -> scroll = 40
		assertEquals(40, sb.mouseDragged(60));

		// Drag past bottom of track -> clamps to maxScroll (80)
		assertEquals(80, sb.mouseDragged(250));

		// Drag above top of track -> clamps to 0
		assertEquals(0, sb.mouseDragged(-50));

		assertTrue(sb.mouseReleased());
		assertFalse(sb.isDragging());
		assertEquals(-1, sb.mouseDragged(60));
	}

	@Test
	void clickingOnTrackJumpsTowardPointer() {
		ScrollbarHelper sb = new ScrollbarHelper();
		sb.update(100, 20, 6, 100, 100, 20, 0);

		// Click near bottom of track (y = 110) -> thumb center moves to 110 -> top = 100 -> maxScroll 80
		int jumped = sb.mouseClicked(103, 110);
		assertEquals(80, jumped);
		assertTrue(sb.isDragging());
		assertTrue(sb.mouseReleased());
	}
}
