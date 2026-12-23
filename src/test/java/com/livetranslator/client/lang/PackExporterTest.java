package com.livetranslator.client.lang;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.livetranslator.client.config.TranslatorConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

class PackExporterTest {

	@Test
	void exportsCleanReleaseZipWithVanillaModAssetsAndPackIconWhileExcludingDevFiles(@TempDir Path tempDir) throws Exception {
		Path packRoot = tempDir.resolve("resourcepacks").resolve("Esperanto-Pack");
		Files.createDirectories(packRoot.resolve("assets/minecraft/lang"));
		Files.createDirectories(packRoot.resolve("assets/minecraft/font"));
		Files.createDirectories(packRoot.resolve("assets/modmenu/lang"));
		Files.createDirectories(packRoot.resolve("exports"));

		// Valid release files
		String mcmetaContent = "{\"pack\":{\"pack_format\":98,\"description\":\"Esperanto\"}}";
		Files.writeString(packRoot.resolve("pack.mcmeta"), mcmetaContent, StandardCharsets.UTF_8);
		byte[] pngBytes = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
		Files.write(packRoot.resolve("pack.png"), pngBytes);
		Files.writeString(packRoot.resolve("assets/minecraft/lang/eo_uy.json"),
				"{\"block.minecraft.stone\":\"Ŝtono\"}\n", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("assets/minecraft/font/default.json"),
				"{\"providers\":[]}\n", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("assets/modmenu/lang/eo_uy.json"),
				"{\"modmenu.title\":\"Modoj\"}\n", StandardCharsets.UTF_8);

		// Working / dev / temp / OS junk files that MUST be excluded
		Files.writeString(packRoot.resolve("flags.json"), "[\"block.minecraft.stone\"]\n", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("glossary.json"), "{\"Redstone\":\"Ruĝŝtono\"}\n", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("qa_ignores.json"), "[\"entity.minecraft.creeper\"]\n", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("ref_tr_tr.json"), "{\"block.minecraft.stone\":\"Taş\"}\n", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("ref_en_us.json"), "{\"block.minecraft.stone\":\"Stone\"}\n", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("pack.mcmeta.tmp"), "partial", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("notes.txt"), "todo", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("exports/old-export.zip"), "old", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("assets/minecraft/lang/eo_uy.json.tmp"), "partial", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("assets/minecraft/lang/ref_fr_fr.json"), "{}", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("assets/minecraft/lang/flags.json"), "[]", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("assets/minecraft/lang/glossary.json"), "{}", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("assets/minecraft/lang/qa_ignores.json"), "[]", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("assets/minecraft/.DS_Store"), "mac", StandardCharsets.UTF_8);
		Files.writeString(packRoot.resolve("assets/modmenu/Thumbs.db"), "win", StandardCharsets.UTF_8);

		Path outZip = PackExporter.defaultExportPath(packRoot, "Esperanto-Pack", "eo_uy");
		PackExporter.ExportResult result = PackExporter.exportPack(packRoot, outZip);

		assertEquals(packRoot.resolve("exports").resolve("Esperanto-Pack-eo_uy.zip").toAbsolutePath().normalize(),
				result.zipPath());
		assertTrue(Files.isRegularFile(result.zipPath()));
		assertTrue(result.includedPackIcon());
		assertEquals(5, result.fileCount());
		assertEquals(2, result.namespaceCount());
		assertTrue(result.sizeBytes() > 0);
		assertFalse(Files.exists(outZip.resolveSibling(outZip.getFileName() + ".tmp")));

		Map<String, byte[]> entries = readZipEntries(result.zipPath());
		assertEquals(
				List.of(
						"pack.mcmeta",
						"pack.png",
						"assets/minecraft/font/default.json",
						"assets/minecraft/lang/eo_uy.json",
						"assets/modmenu/lang/eo_uy.json"
				),
				new ArrayList<>(entries.keySet())
		);

		// Verify forward slashes only and exact file contents
		for (String name : entries.keySet()) {
			assertFalse(name.contains("\\"), "ZIP entry must use forward slashes: " + name);
		}
		assertEquals(mcmetaContent, new String(entries.get("pack.mcmeta"), StandardCharsets.UTF_8));
		assertArrayEquals(pngBytes, entries.get("pack.png"));
		JsonObject vanillaLang = JsonParser.parseString(
				new String(entries.get("assets/minecraft/lang/eo_uy.json"), StandardCharsets.UTF_8)).getAsJsonObject();
		assertEquals("Ŝtono", vanillaLang.get("block.minecraft.stone").getAsString());
		JsonObject modLang = JsonParser.parseString(
				new String(entries.get("assets/modmenu/lang/eo_uy.json"), StandardCharsets.UTF_8)).getAsJsonObject();
		assertEquals("Modoj", modLang.get("modmenu.title").getAsString());
	}

	@Test
	void packManagerExportFlushesPendingSavesAndExcludesWorkingFiles(@TempDir Path tempDir) throws Exception {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Live-Pack", "eo_uy", "Esperanto", "Worldwide", false, List.of("en_us"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, cfg);
		try {
			manager.setNamespaceResolver(key -> key.startsWith("modmenu.") ? "modmenu" : "minecraft");
			manager.load(true);

			// Drop a custom ref file inside pack root
			Files.writeString(manager.getPackRoot().resolve("ref_de_de.json"),
					"{\"block.minecraft.stone\":\"Stein\"}\n", StandardCharsets.UTF_8);

			// Make rapid edits without calling flushPendingSaves() manually
			manager.set("block.minecraft.stone", "Ŝtono");
			manager.set("modmenu.title", "Modoj");
			manager.toggleFlag("block.minecraft.stone");
			manager.setPinnedTerm("Stone", "Ŝtono");

			PackExporter.ExportResult result = manager.exportReleaseZip();

			// Verify working files exist on disk (flushed) but are NOT inside the release ZIP
			assertTrue(Files.isRegularFile(manager.getPackRoot().resolve("flags.json")));
			assertTrue(Files.isRegularFile(manager.getPackRoot().resolve("glossary.json")));
			assertTrue(Files.isRegularFile(manager.getPackRoot().resolve("ref_de_de.json")));

			assertFalse(result.includedPackIcon());
			assertEquals(3, result.fileCount());
			assertEquals(2, result.namespaceCount());

			Map<String, byte[]> entries = readZipEntries(result.zipPath());
			assertEquals(
					List.of(
							"pack.mcmeta",
							"assets/minecraft/lang/eo_uy.json",
							"assets/modmenu/lang/eo_uy.json"
					),
					new ArrayList<>(entries.keySet())
			);

			// Confirm the debounced edits were flushed into the ZIP
			JsonObject vanilla = JsonParser.parseString(
					new String(entries.get("assets/minecraft/lang/eo_uy.json"), StandardCharsets.UTF_8)).getAsJsonObject();
			assertEquals("Ŝtono", vanilla.get("block.minecraft.stone").getAsString());
			JsonObject mod = JsonParser.parseString(
					new String(entries.get("assets/modmenu/lang/eo_uy.json"), StandardCharsets.UTF_8)).getAsJsonObject();
			assertEquals("Modoj", mod.get("modmenu.title").getAsString());

			// Update a translation and re-export: ZIP should atomically reflect latest content
			manager.set("block.minecraft.stone", "Ŝtono Nova");
			PackExporter.ExportResult second = manager.exportReleaseZip();
			assertEquals(result.zipPath(), second.zipPath());
			Map<String, byte[]> updatedEntries = readZipEntries(second.zipPath());
			JsonObject updatedVanilla = JsonParser.parseString(
					new String(updatedEntries.get("assets/minecraft/lang/eo_uy.json"), StandardCharsets.UTF_8)).getAsJsonObject();
			assertEquals("Ŝtono Nova", updatedVanilla.get("block.minecraft.stone").getAsString());
		} finally {
			manager.shutdown();
		}
	}

	@Test
	void defaultExportPathAvoidsDuplicateLangCodeSuffix(@TempDir Path tempDir) {
		Path root = tempDir.resolve("MyPack");
		assertEquals(root.resolve("exports/MyPack-eo_uy.zip"),
				PackExporter.defaultExportPath(root, "MyPack", "eo_uy"));
		assertEquals(root.resolve("exports/MyPack-eo_uy.zip"),
				PackExporter.defaultExportPath(root, "MyPack-eo_uy", "eo_uy"));
		assertEquals(root.resolve("exports/MyPack_eo_uy.zip"),
				PackExporter.defaultExportPath(root, "MyPack_eo_uy", "eo_uy"));
	}

	@Test
	void exportsWithCustomPackNameDescriptionAndConvertedIcon(@TempDir Path tempDir) throws Exception {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Work-Pack", "eo_uy", "Esperanto", "Worldwide", false, List.of("en_us"));
		cfg.setProjectExportName("Work-Pack", "eo_uy", "Esperanto Deluxe 1.0");

		// Verify export name persists across config reload
		TranslatorConfig reloadedCfg = new TranslatorConfig(tempDir);
		reloadedCfg.load();
		assertEquals("Esperanto Deluxe 1.0", reloadedCfg.getProjectExportName("Work-Pack", "eo_uy"));

		TranslationPackManager manager = new TranslationPackManager(tempDir, reloadedCfg);
		try {
			manager.load(true);
			manager.set("block.minecraft.stone", "Ŝtono");
			manager.setPackDescription("§aEsperanto §fDeluxe Translation");

			// Convert a rectangular image into pack.png inside the pack root
			Path rawImg = tempDir.resolve("logo.png");
			java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage(320, 200, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			javax.imageio.ImageIO.write(bi, "png", rawImg.toFile());
			PackIconConverter.convertToPackPng(rawImg, manager.getPackRoot().resolve("pack.png"));

			Path customZip = PackExporter.exportPathForName(
					manager.getPackRoot(), "Esperanto Deluxe 1.0.zip", "Work-Pack", "eo_uy");
			assertEquals("Esperanto Deluxe 1.0.zip", customZip.getFileName().toString());

			PackExporter.ExportResult result = manager.exportReleaseZip(customZip);
			assertTrue(result.includedPackIcon());
			assertEquals(3, result.fileCount());

			Map<String, byte[]> entries = readZipEntries(result.zipPath());
			assertTrue(entries.containsKey("pack.png"));
			JsonObject mcmeta = JsonParser.parseString(
					new String(entries.get("pack.mcmeta"), StandardCharsets.UTF_8)).getAsJsonObject();
			assertEquals("§aEsperanto §fDeluxe Translation",
					mcmeta.getAsJsonObject("pack").get("description").getAsString());
			assertTrue(mcmeta.getAsJsonObject("language").has("eo_uy"));
		} finally {
			manager.shutdown();
		}
	}

	@Test
	void sanitizesCustomExportNamesSafely(@TempDir Path tempDir) {
		Path root = tempDir.resolve("Pack");
		assertEquals(root.resolve("exports/My Pack.zip"),
				PackExporter.exportPathForName(root, "  My Pack.zip  ", "Pack", "eo_uy"));
		assertEquals(root.resolve("exports/SafeName.zip"),
				PackExporter.exportPathForName(root, "../Safe:Name*", "Pack", "eo_uy"));
		assertEquals(root.resolve("exports/Pack-eo_uy.zip"),
				PackExporter.exportPathForName(root, "   ", "Pack", "eo_uy"));
		assertEquals(root.resolve("exports/_CON.zip"),
				PackExporter.exportPathForName(root, "CON", "Pack", "eo_uy"));
	}

	@Test
	void failsCleanlyWhenPackMcmetaIsMissing(@TempDir Path tempDir) throws Exception {
		Path emptyPack = tempDir.resolve("BrokenPack");
		Files.createDirectories(emptyPack);
		Path outZip = emptyPack.resolve("exports/BrokenPack-en.zip");
		assertThrows(IOException.class, () -> PackExporter.exportPack(emptyPack, outZip));
		assertFalse(Files.exists(outZip));
	}

	private static Map<String, byte[]> readZipEntries(Path zipPath) throws IOException {
		Map<String, byte[]> map = new LinkedHashMap<>();
		try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipPath), StandardCharsets.UTF_8)) {
			ZipEntry entry;
			while ((entry = zis.getNextEntry()) != null) {
				map.put(entry.getName(), zis.readAllBytes());
				zis.closeEntry();
			}
		}
		return map;
	}
}
