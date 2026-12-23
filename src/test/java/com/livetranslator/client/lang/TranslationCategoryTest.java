package com.livetranslator.client.lang;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TranslationCategoryTest {

	@Test
	void matchesPrefixCategoriesAccurately() {
		assertTrue(TranslationCategory.ALL.matches("block.minecraft.stone"));
		assertTrue(TranslationCategory.ALL.matches("anything.at.all"));

		assertTrue(TranslationCategory.BLOCK.matches("block.minecraft.oak_planks"));
		assertFalse(TranslationCategory.BLOCK.matches("item.minecraft.apple"));

		assertTrue(TranslationCategory.ITEM.matches("item.minecraft.diamond_sword"));
		assertTrue(TranslationCategory.POTION.matches("item.minecraft.potion.effect.healing"));
		assertTrue(TranslationCategory.POTION.matches("item.minecraft.splash_potion.effect.healing"));
		assertTrue(TranslationCategory.POTION.matches("item.minecraft.lingering_potion.effect.healing"));
		assertTrue(TranslationCategory.POTION.matches("item.minecraft.tipped_arrow.effect.healing"));
		assertTrue(TranslationCategory.POTION.matches("item.mymod.potion.effect.haste"));
		assertFalse(TranslationCategory.POTION.matches("item.minecraft.diamond_sword"));
		assertTrue(TranslationCategory.ITEM.matches("item.minecraft.potion.effect.healing"));

		assertTrue(TranslationCategory.OPTIONS.matches("options.fov"));
		assertTrue(TranslationCategory.CONTROLS.matches("key.jump"));
		assertTrue(TranslationCategory.GAMEMODE.matches("gameMode.survival"));
	}

	@Test
	void otherCategoryMatchesOnlyUnclassifiedKeys() {
		assertFalse(TranslationCategory.OTHER.matches("block.minecraft.stone"));
		assertFalse(TranslationCategory.OTHER.matches("item.minecraft.potion.effect.water"));
		assertFalse(TranslationCategory.OTHER.matches("options.renderDistance"));
		assertFalse(TranslationCategory.OTHER.matches("advancements.story.root.title"));

		assertTrue(TranslationCategory.OTHER.matches("narration.button"));
		assertTrue(TranslationCategory.OTHER.matches("selectWorld.create"));
		assertTrue(TranslationCategory.OTHER.matches("custom.key"));

		assertEquals(TranslationCategory.BLOCK, TranslationCategory.primaryFor("block.minecraft.stone"));
		assertEquals(TranslationCategory.ITEM, TranslationCategory.primaryFor("item.minecraft.potion.effect.water"));
		assertEquals(TranslationCategory.OTHER, TranslationCategory.primaryFor("custom.key"));
		assertEquals(TranslationCategory.OTHER, TranslationCategory.primaryFor("nodot"));
	}
}
