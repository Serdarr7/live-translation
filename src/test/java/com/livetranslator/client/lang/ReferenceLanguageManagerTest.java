package com.livetranslator.client.lang;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ReferenceLanguageManagerTest {

	@Test
	void discoversMultipleNamespacesAndTracksKeyOwnership() {
		ReferenceLanguageManager refs = new ReferenceLanguageManager();
		try {
			Map<String, Map<String, Map<String, String>>> sources = Map.of(
					"minecraft", Map.of(
							"en_us", Map.of(
									"block.minecraft.stone", "Stone",
									"gui.done", "Done"
							),
							"fr_fr", Map.of(
									"block.minecraft.stone", "Roche",
									"gui.done", "Terminé"
							)
					),
					"modmenu", Map.of(
							"en_us", Map.of(
									"modmenu.title", "Mods",
									"modmenu.search", "Search for mods",
									// Even if a mod repeats a vanilla key, minecraft retains ownership and text
									"gui.done", "Mod Override Done"
							),
							"fr_fr", Map.of(
									"modmenu.title", "Mods (FR)"
							)
					),
					"create", Map.of(
							"en_us", Map.of(
									"block.create.cogwheel", "Cogwheel",
									"item.create.wrench", "Wrench"
							)
					)
			);

			Map<String, String> names = Map.of(
					"modmenu", "Mod Menu",
					"create", "Create"
			);

			refs.loadFromNamespaceMaps(List.of("en_us", "fr_fr"), sources, ns -> names.getOrDefault(ns, ns));

			assertTrue(refs.isLoaded());
			assertTrue(refs.hasModNamespaces());

			// Namespaces ordered: Vanilla first, then mods alphabetically by display name
			List<ReferenceLanguageManager.NamespaceInfo> nsList = refs.getNamespaces();
			assertEquals(3, nsList.size());
			assertEquals("minecraft", nsList.get(0).id());
			assertEquals("Minecraft", nsList.get(0).displayName());
			assertEquals(2, nsList.get(0).keyCount());
			assertEquals("create", nsList.get(1).id());
			assertEquals("Create", nsList.get(1).displayName());
			assertEquals(2, nsList.get(1).keyCount());
			assertEquals("modmenu", nsList.get(2).id());
			assertEquals("Mod Menu", nsList.get(2).displayName());
			assertEquals(2, nsList.get(2).keyCount());

			// Key ownership and text preservation
			assertEquals("minecraft", refs.getNamespace("block.minecraft.stone"));
			assertEquals("minecraft", refs.getNamespace("gui.done"));
			assertEquals("Done", refs.getRaw("en_us", "gui.done"));
			assertEquals("modmenu", refs.getNamespace("modmenu.title"));
			assertEquals("create", refs.getNamespace("block.create.cogwheel"));

			// Per-namespace & mod-only key lists
			assertEquals(6, refs.getAllKeys().size());
			assertEquals(4, refs.getModKeys().size());
			assertEquals(List.of("block.minecraft.stone", "gui.done"), refs.getKeysForNamespace("minecraft"));
			assertEquals(List.of("block.create.cogwheel", "item.create.wrench"), refs.getKeysForNamespace("create"));
			assertEquals(List.of("modmenu.search", "modmenu.title"), refs.getKeysForNamespace("modmenu"));

			// Multi-language references merge vanilla + mod translations
			assertEquals("Roche", refs.getRaw("fr_fr", "block.minecraft.stone"));
			assertEquals("Mods (FR)", refs.getRaw("fr_fr", "modmenu.title"));
			assertEquals("", refs.getRaw("fr_fr", "block.create.cogwheel"));
		} finally {
			refs.shutdown();
		}
	}

	@Test
	void infersNamespaceFromKeyStructureWhenMissingFromReferences() {
		Set<String> known = Set.of("minecraft", "create", "modmenu", "livetranslator", "c", "options");

		assertEquals("create", ReferenceLanguageManager.inferNamespaceFromKey("block.create.cogwheel", known));
		assertEquals("create", ReferenceLanguageManager.inferNamespaceFromKey("item.create.wrench", known));
		assertEquals("livetranslator", ReferenceLanguageManager.inferNamespaceFromKey("key.category.livetranslator.main", known));
		assertEquals("livetranslator", ReferenceLanguageManager.inferNamespaceFromKey("key.livetranslator.open_browser", known));
		assertEquals("c", ReferenceLanguageManager.inferNamespaceFromKey("tag.item.c.ingots", known));
		assertEquals("modmenu", ReferenceLanguageManager.inferNamespaceFromKey("modmenu.summaryTranslation.foo", known));

		// Vanilla keys and unknown namespaces should not be misclassified as mods
		assertNull(ReferenceLanguageManager.inferNamespaceFromKey("block.minecraft.stone", known));
		assertNull(ReferenceLanguageManager.inferNamespaceFromKey("block.unloadedmod.widget", known));
		// Reserved vanilla key prefixes are protected even if a namespace shares the prefix name
		assertNull(ReferenceLanguageManager.inferNamespaceFromKey("options.fov", known));
	}

	@Test
	void mergesUnindexedCustomAndUninstalledModKeysIntoBrowserIndex() {
		ReferenceLanguageManager refs = new ReferenceLanguageManager();
		try {
			Map<String, Map<String, Map<String, String>>> sources = Map.of(
					"minecraft", Map.of(
							"en_us", Map.of("block.minecraft.stone", "Stone")
					),
					"create", Map.of(
							"en_us", Map.of("block.create.cogwheel", "Cogwheel")
					)
			);
			refs.loadFromNamespaceMaps(List.of("en_us"), sources, ns -> "create".equals(ns) ? "Create" : ns);

			// Fast path when no extra keys are new
			ReferenceLanguageManager.MergedKeyIndex fast = refs.buildMergedKeyIndex(
					List.of("block.minecraft.stone"), key -> "minecraft");
			assertSame(refs.getAllKeys(), fast.allKeys());

			// Merge:
			// 1. Custom server key not in en_us -> falls back to minecraft
			// 2. Unindexed key for installed mod "create" -> inferred as "create"
			// 3. Translated key from an uninstalled mod "oldmod" -> uses fallback lookup
			ReferenceLanguageManager.MergedKeyIndex merged = refs.buildMergedKeyIndex(
					List.of("myserver.quest_1", "item.create.missing_from_en_us", "oldmod.banner"),
					key -> key.startsWith("oldmod.") ? "oldmod" : "minecraft"
			);

			assertEquals(5, merged.allKeys().size());
			assertTrue(merged.allKeys().contains("myserver.quest_1"));
			assertTrue(merged.allKeys().contains("item.create.missing_from_en_us"));
			assertTrue(merged.allKeys().contains("oldmod.banner"));

			assertEquals("minecraft", merged.namespaceOf("myserver.quest_1"));
			assertEquals("create", merged.namespaceOf("item.create.missing_from_en_us"));
			assertEquals("oldmod", merged.namespaceOf("oldmod.banner"));

			assertEquals(List.of("block.minecraft.stone", "myserver.quest_1"), merged.keysForNamespace("minecraft"));
			assertEquals(List.of("block.create.cogwheel", "item.create.missing_from_en_us"), merged.keysForNamespace("create"));
			assertEquals(List.of("oldmod.banner"), merged.keysForNamespace("oldmod"));
			assertEquals(3, merged.namespaces().size());
		} finally {
			refs.shutdown();
		}
	}
}
