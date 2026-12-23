package com.livetranslator.client.pick;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScreenTextTrackerTest {

	@Test
	void deprioritizesWrapperKeysWhileKeepingThemAccessible() {
		List<String> prioritized = ScreenTextTracker.prioritizeKeys(
				List.of("options.generic_value", "options.renderDistance", "options.chunks")
		);
		assertEquals(
				List.of("options.renderDistance", "options.chunks", "options.generic_value"),
				prioritized
		);
	}

	@Test
	void extractsAndPrioritizesCompoundButtonKeys() {
		Component compound = Component.translatable(
				"options.generic_value",
				Component.translatable("options.fov"),
				Component.translatable("options.fov.min")
		);
		assertTrue(ScreenTextTracker.hasTranslatableKey(compound));
		assertFalse(ScreenTextTracker.hasTranslatableKey(Component.literal("Plain literal text")));

		List<String> keys = ScreenTextTracker.extractAllKeys(compound);
		assertEquals(List.of("options.fov", "options.fov.min", "options.generic_value"), keys);

		// extractFirstKey skips empty keys and recurses into nested args
		Component emptyOuter = Component.translatable("", Component.translatable("item.minecraft.apple"));
		assertEquals("item.minecraft.apple", ScreenTextTracker.extractFirstKey(emptyOuter));

		// Lazy record + findAt resolves keys on hit
		ScreenTextTracker.setTrackingEnabled(true);
		ScreenTextTracker.beginFrame();
		try {
			ScreenTextTracker.record(compound, 10, 20, 80, 12);
			ScreenTextTracker.Region hit = ScreenTextTracker.findAt(30, 25);
			assertNotNull(hit);
			assertEquals(List.of("options.fov", "options.fov.min", "options.generic_value"), hit.keys());
		} finally {
			ScreenTextTracker.setTrackingEnabled(false);
			ScreenTextTracker.beginFrame();
		}
	}
}
