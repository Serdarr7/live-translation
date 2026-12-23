package com.livetranslator.client.lang;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.livetranslator.client.config.TranslatorConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TranslationPackManagerTest {

	@Test
	void flushesRapidEditsAndFlagsInOrder(@TempDir Path tempDir) throws Exception {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Test-Pack", "eo_uy", "Esperanto", "Worldwide", false, List.of("en_us"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, cfg);
		try {
			manager.load(true);
			for (int i = 0; i < 10; i++) {
				manager.set("key." + i, "val_" + i);
			}
			manager.set("key.0", "val_0_updated");
			manager.toggleFlag("key.3");
			manager.flushPendingSaves();

			String langJson = Files.readString(manager.getLangFilePath(), StandardCharsets.UTF_8);
			JsonObject obj = JsonParser.parseString(langJson).getAsJsonObject();
			assertEquals(10, obj.size());
			assertEquals("val_0_updated", obj.get("key.0").getAsString());
			assertEquals("val_9", obj.get("key.9").getAsString());

			Path flagsPath = manager.getPackRoot().resolve("flags.json");
			assertTrue(Files.isRegularFile(flagsPath));
			assertTrue(Files.readString(flagsPath, StandardCharsets.UTF_8).contains("key.3"));
		} finally {
			manager.shutdown();
		}
	}

	@Test
	void updatesPackMcmetaCleanlyWhilePreservingExistingFields(@TempDir Path tempDir) throws Exception {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Meta-Pack", "eo_uy", "Esperanto", "Earth", false, List.of("en_us"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, cfg);
		try {
			manager.load(true);
			Path mcmeta = manager.getPackRoot().resolve("pack.mcmeta");
			JsonObject initial = JsonParser.parseString(Files.readString(mcmeta, StandardCharsets.UTF_8)).getAsJsonObject();
			int expectedFormat = TranslationPackManager.detectResourcePackFormat()[0];
			assertEquals(expectedFormat, initial.getAsJsonObject("pack").get("pack_format").getAsInt());

			// Inject an extra custom field and a second language entry into pack.mcmeta
			initial.addProperty("custom_root_field", "keep_me");
			initial.getAsJsonObject("pack").addProperty("description", "My Custom Description");
			JsonObject otherLang = new JsonObject();
			otherLang.addProperty("name", "Toki Pona");
			otherLang.addProperty("region", "ma");
			otherLang.addProperty("bidirectional", false);
			initial.getAsJsonObject("language").add("tok", otherLang);
			Files.writeString(mcmeta, initial.toString(), StandardCharsets.UTF_8);

			// Update Display Name, Region, and Bidirectional in config and sync mcmeta
			cfg.updateProject("Meta-Pack", "eo_uy", "Esperanto Updated", "Worldwide", true, List.of("en_us"));
			manager.applyConfig(cfg);
			manager.updateMcmeta();

			JsonObject merged = JsonParser.parseString(Files.readString(mcmeta, StandardCharsets.UTF_8)).getAsJsonObject();
			assertEquals("keep_me", merged.get("custom_root_field").getAsString());
			assertEquals("My Custom Description", merged.getAsJsonObject("pack").get("description").getAsString());
			assertTrue(merged.getAsJsonObject("language").has("tok"));

			JsonObject eo = merged.getAsJsonObject("language").getAsJsonObject("eo_uy");
			assertEquals("Esperanto Updated", eo.get("name").getAsString());
			assertEquals("Worldwide", eo.get("region").getAsString());
			assertTrue(eo.get("bidirectional").getAsBoolean());
		} finally {
			manager.shutdown();
		}
	}

	@Test
	void tracksRemovedKeysInMemoryForLivePreview(@TempDir Path tempDir) {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Clear-Pack", "eo_uy", "Esperanto", "Earth", false, List.of("en_us"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, cfg);
		try {
			manager.load(true);
			manager.set("block.minecraft.stone", "Sttono");
			assertFalse(manager.isRemoved("block.minecraft.stone"));

			manager.remove("block.minecraft.stone");
			assertFalse(manager.has("block.minecraft.stone"));
			assertTrue(manager.isRemoved("block.minecraft.stone"));

			manager.set("block.minecraft.stone", "Stono");
			assertTrue(manager.has("block.minecraft.stone"));
			assertFalse(manager.isRemoved("block.minecraft.stone"));
		} finally {
			manager.shutdown();
		}
	}

	@Test
	void persistsPinnedGlossaryTermsInPackRootOutsideAssets(@TempDir Path tempDir) throws Exception {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Glossary-Pack", "eo_uy", "Esperanto", "Earth", false, List.of("en_us"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, cfg);
		try {
			manager.load(true);
			manager.setPinnedTerm("Redstone", "Ruĝŝtono");
			manager.setPinnedTerm("Oak", "Kverko");
			// Case-insensitive update replaces existing entry cleanly
			manager.setPinnedTerm("redstone", "Ruĝa Ŝtono");
			manager.flushPendingSaves();

			Path glossaryPath = manager.getGlossaryFilePath();
			assertEquals(manager.getPackRoot().resolve("glossary.json"), glossaryPath);
			assertTrue(Files.isRegularFile(glossaryPath));
			assertEquals(2, manager.pinnedTermCount());
			assertEquals("Ruĝa Ŝtono", manager.getPinnedTerm("Redstone"));

			// Reload from disk in a fresh manager instance
			TranslationPackManager reloaded = new TranslationPackManager(tempDir, cfg);
			try {
				reloaded.load(false);
				assertEquals(2, reloaded.pinnedTermCount());
				assertEquals("Ruĝa Ŝtono", reloaded.getPinnedTerm("REDSTONE"));
				assertEquals("Kverko", reloaded.getPinnedTerm("oak"));

				assertTrue(reloaded.removePinnedTerm("OAK"));
				reloaded.flushPendingSaves();
				assertEquals(1, reloaded.pinnedTermCount());
				assertNull(reloaded.getPinnedTerm("Oak"));
			} finally {
				reloaded.shutdown();
			}
		} finally {
			manager.shutdown();
		}
	}

	@Test
	void savesAndReloadsTranslationsPerNamespace(@TempDir Path tempDir) throws Exception {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("MultiNs-Pack", "eo_uy", "Esperanto", "Earth", false, List.of("en_us"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, cfg);
		try {
			manager.setNamespaceResolver(key -> {
				if (key.startsWith("modmenu.")) {
					return "modmenu";
				}
				if (key.startsWith("block.create.")) {
					return "create";
				}
				return "minecraft";
			});
			manager.load(true);

			manager.set("block.minecraft.stone", "Ŝtono");
			manager.set("modmenu.title", "Modoj");
			manager.set("block.create.cogwheel", "Dentrado");
			manager.flushPendingSaves();

			Path vanillaPath = manager.getLangFilePath("minecraft");
			Path modMenuPath = manager.getLangFilePath("modmenu");
			Path createPath = manager.getLangFilePath("create");

			assertEquals(manager.getLangFilePath(), vanillaPath);
			assertTrue(Files.isRegularFile(vanillaPath));
			assertTrue(Files.isRegularFile(modMenuPath));
			assertTrue(Files.isRegularFile(createPath));

			JsonObject vanillaObj = JsonParser.parseString(Files.readString(vanillaPath, StandardCharsets.UTF_8)).getAsJsonObject();
			JsonObject modMenuObj = JsonParser.parseString(Files.readString(modMenuPath, StandardCharsets.UTF_8)).getAsJsonObject();
			JsonObject createObj = JsonParser.parseString(Files.readString(createPath, StandardCharsets.UTF_8)).getAsJsonObject();

			assertEquals(1, vanillaObj.size());
			assertEquals("Ŝtono", vanillaObj.get("block.minecraft.stone").getAsString());
			assertEquals(1, modMenuObj.size());
			assertEquals("Modoj", modMenuObj.get("modmenu.title").getAsString());
			assertEquals(1, createObj.size());
			assertEquals("Dentrado", createObj.get("block.create.cogwheel").getAsString());

			// Reload in a fresh manager without a resolver (simulating an uninstalled mod):
			// all keys load and stay in their original namespace files when saving new vanilla edits.
			TranslationPackManager reloaded = new TranslationPackManager(tempDir, cfg);
			try {
				reloaded.load(false);
				assertEquals(3, reloaded.size());
				assertEquals("Ŝtono", reloaded.get("block.minecraft.stone"));
				assertEquals("Modoj", reloaded.get("modmenu.title"));
				assertEquals("Dentrado", reloaded.get("block.create.cogwheel"));
				assertEquals("modmenu", reloaded.getNamespaceForKey("modmenu.title"));
				assertEquals("create", reloaded.getNamespaceForKey("block.create.cogwheel"));

				reloaded.set("gui.done", "Farite");
				reloaded.flushPendingSaves();

				JsonObject vanillaAfter = JsonParser.parseString(Files.readString(vanillaPath, StandardCharsets.UTF_8)).getAsJsonObject();
				JsonObject modMenuAfter = JsonParser.parseString(Files.readString(modMenuPath, StandardCharsets.UTF_8)).getAsJsonObject();
				assertEquals(2, vanillaAfter.size());
				assertEquals("Farite", vanillaAfter.get("gui.done").getAsString());
				assertFalse(vanillaAfter.has("modmenu.title"));
				assertEquals("Modoj", modMenuAfter.get("modmenu.title").getAsString());
			} finally {
				reloaded.shutdown();
			}
		} finally {
			manager.shutdown();
		}
	}

	@Test
	void removesEmptyModNamespaceFileWhenLastModKeyIsCleared(@TempDir Path tempDir) throws Exception {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Cleanup-Pack", "eo_uy", "Esperanto", "Earth", false, List.of("en_us"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, cfg);
		try {
			manager.setNamespaceResolver(key -> key.startsWith("modmenu.") ? "modmenu" : "minecraft");
			manager.load(true);

			manager.set("block.minecraft.stone", "Ŝtono");
			manager.set("modmenu.title", "Modoj");
			manager.flushPendingSaves();

			Path modMenuFile = manager.getLangFilePath("modmenu");
			assertTrue(Files.isRegularFile(modMenuFile));

			manager.remove("modmenu.title");
			manager.flushPendingSaves();

			assertFalse(Files.exists(modMenuFile));
			assertFalse(Files.exists(manager.getPackRoot().resolve("assets").resolve("modmenu")));
			assertTrue(Files.isRegularFile(manager.getLangFilePath("minecraft")));
		} finally {
			manager.shutdown();
		}
	}

	@Test
	void sanitizesNamespacesSafely() {
		assertEquals("minecraft", TranslationPackManager.sanitizeNamespace(null));
		assertEquals("minecraft", TranslationPackManager.sanitizeNamespace(""));
		assertEquals("minecraft", TranslationPackManager.sanitizeNamespace("..."));
		assertEquals("modmenu", TranslationPackManager.sanitizeNamespace("ModMenu"));
		assertEquals("fabric-api", TranslationPackManager.sanitizeNamespace("fabric-api"));
		assertEquals("evil", TranslationPackManager.sanitizeNamespace("../evil/"));
	}

	@Test
	void persistsIgnoredSameAsEnKeysAndUpgradesOlderPackMcmetaFormat(@TempDir Path tempDir) throws Exception {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Upgrade-Pack", "eo_uy", "Esperanto", "Earth", false, List.of("en_us"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, cfg);
		try {
			manager.load(true);
			// Simulate an older pack.mcmeta with outdated pack_format and max_format
			Path mcmeta = manager.getPackRoot().resolve("pack.mcmeta");
			Files.writeString(mcmeta, """
					{
					  "pack": {
					    "pack_format": 34,
					    "min_format": [34, 0],
					    "max_format": [34, 1],
					    "description": "Legacy Pack"
					  },
					  "language": {
					    "eo_uy": { "name": "Esperanto", "region": "Earth", "bidirectional": false }
					  }
					}
					""", StandardCharsets.UTF_8);

			manager.updateMcmeta();
			JsonObject upgraded = JsonParser.parseString(Files.readString(mcmeta, StandardCharsets.UTF_8)).getAsJsonObject();
			JsonObject packObj = upgraded.getAsJsonObject("pack");
			int[] curFmt = TranslationPackManager.detectResourcePackFormat();
			assertEquals(curFmt[0], packObj.get("pack_format").getAsInt());
			assertEquals(34, packObj.getAsJsonArray("min_format").get(0).getAsInt());
			assertEquals(curFmt[0], packObj.getAsJsonArray("max_format").get(0).getAsInt());
			assertEquals("Legacy Pack", packObj.get("description").getAsString());

			// Persist per-key "Same as EN" ignores in qa_ignores.json
			assertTrue(manager.toggleSameAsEnIgnored("entity.minecraft.creeper"));
			assertTrue(manager.isSameAsEnIgnored("entity.minecraft.creeper"));
			manager.flushPendingSaves();
			assertTrue(Files.isRegularFile(manager.getQaIgnoresFilePath()));

			TranslationPackManager reloaded = new TranslationPackManager(tempDir, cfg);
			try {
				reloaded.load(false);
				assertTrue(reloaded.isSameAsEnIgnored("entity.minecraft.creeper"));
				assertFalse(reloaded.toggleSameAsEnIgnored("entity.minecraft.creeper"));
				assertFalse(reloaded.isSameAsEnIgnored("entity.minecraft.creeper"));
			} finally {
				reloaded.shutdown();
			}
		} finally {
			manager.shutdown();
		}
	}

	@Test
	void dirtyNamespaceTrackingAvoidsRewritingUnchangedModFiles(@TempDir Path tempDir) throws Exception {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("DirtyNs-Pack", "eo_uy", "Esperanto", "Earth", false, List.of("en_us"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, cfg);
		try {
			manager.setNamespaceResolver(key -> key.startsWith("modmenu.") ? "modmenu" : "minecraft");
			manager.load(true);
			manager.set("block.minecraft.stone", "Ŝtono");
			manager.set("modmenu.title", "Modoj");
			manager.flushPendingSaves();

			Path modFile = manager.getLangFilePath("modmenu");
			java.nio.file.attribute.FileTime sentinel = java.nio.file.attribute.FileTime.fromMillis(1_000_000_000L);
			Files.setLastModifiedTime(modFile, sentinel);

			// Editing a vanilla key should only rewrite minecraft's lang file, leaving modmenu untouched
			manager.set("gui.done", "Farite");
			manager.flushPendingSaves();
			assertEquals(sentinel, Files.getLastModifiedTime(modFile));
		} finally {
			manager.shutdown();
		}
	}

	@Test
	void saveRetriesStopAfterReachingRetryCap(@TempDir Path tempDir) throws Exception {
		// Place a regular file where the resourcepacks/ folder would be so pack directory creation fails reliably
		Files.writeString(tempDir.resolve("resourcepacks"), "not a directory", StandardCharsets.UTF_8);
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Blocked-Pack", "eo_uy", "Esperanto", "Earth", false, List.of("en_us"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, cfg);
		try {
			manager.set("gui.done", "Farite");
			for (int i = 0; i < 6; i++) {
				manager.flushPendingSaves();
			}
			assertEquals(6, manager.getConsecutiveSaveFailures());
			assertFalse(manager.hasPendingSaveScheduled(), "Retries must stop after exceeding retry cap");
		} finally {
			manager.shutdown();
		}
	}
}
