package com.livetranslator.client.lang;

import com.livetranslator.client.config.TranslatorConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TranslationUndoManagerTest {

	@Test
	void undoesAndRedoesTranslateEditAndClear(@TempDir Path tempDir) {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Undo-Pack", "eo_uy", "Esperanto", "Worldwide", false, List.of("en_us"));

		TranslationPackManager pack = new TranslationPackManager(tempDir, cfg);
		TranslationUndoManager undo = new TranslationUndoManager();
		try {
			pack.load(true);

			// 1. Translate a key
			pack.set("block.minecraft.stone", "Stono");
			undo.recordEdit("block.minecraft.stone", null, "Stono");

			// 2. Edit the key
			pack.set("block.minecraft.stone", "Ŝtono");
			undo.recordEdit("block.minecraft.stone", "Stono", "Ŝtono");

			// 3. Clear the key by mistake
			pack.remove("block.minecraft.stone");
			undo.recordEdit("block.minecraft.stone", "Ŝtono", null);

			assertFalse(pack.has("block.minecraft.stone"));
			assertTrue(pack.isRemoved("block.minecraft.stone"));
			assertEquals(3, undo.undoCount());
			assertFalse(undo.canRedo());

			// Undo clear -> restores "Ŝtono"
			TranslationUndoManager.UndoEntry e1 = undo.undo(pack);
			assertNotNull(e1);
			assertEquals("block.minecraft.stone", e1.primaryKey());
			assertEquals("Ŝtono", pack.get("block.minecraft.stone"));
			assertFalse(pack.isRemoved("block.minecraft.stone"));
			assertTrue(undo.canRedo());

			// Undo edit -> restores "Stono"
			assertNotNull(undo.undo(pack));
			assertEquals("Stono", pack.get("block.minecraft.stone"));

			// Undo initial translate -> removes key
			assertNotNull(undo.undo(pack));
			assertFalse(pack.has("block.minecraft.stone"));
			assertFalse(undo.canUndo());

			// Redo all the way back to "Ŝtono"
			assertNotNull(undo.redo(pack));
			assertEquals("Stono", pack.get("block.minecraft.stone"));
			assertNotNull(undo.redo(pack));
			assertEquals("Ŝtono", pack.get("block.minecraft.stone"));

			// New edit clears remaining redo stack
			pack.set("block.minecraft.stone", "Roko");
			undo.recordEdit("block.minecraft.stone", "Ŝtono", "Roko");
			assertFalse(undo.canRedo());
		} finally {
			pack.shutdown();
		}
	}

	@Test
	void ignoresNoOpEditsAndSupportsBatchUndoRedo(@TempDir Path tempDir) {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("Batch-Pack", "eo_uy", "Esperanto", "Worldwide", false, List.of("en_us"));

		TranslationPackManager pack = new TranslationPackManager(tempDir, cfg);
		TranslationUndoManager undo = new TranslationUndoManager();
		try {
			pack.load(true);
			undo.recordEdit("k1", "same", "same");
			undo.recordEdit("k2", null, "");
			assertFalse(undo.canUndo());

			pack.set("k1", "New1");
			pack.set("k2", "New2");
			undo.recordBatch("Replace all", List.of(
					new TranslationUndoManager.EditAction("k1", "Old1", "New1"),
					new TranslationUndoManager.EditAction("k2", null, "New2")
			));
			assertEquals(1, undo.undoCount());

			TranslationUndoManager.UndoEntry undone = undo.undo(pack);
			assertNotNull(undone);
			assertEquals("Old1", pack.get("k1"));
			assertFalse(pack.has("k2"));

			TranslationUndoManager.UndoEntry redone = undo.redo(pack);
			assertNotNull(redone);
			assertEquals("New1", pack.get("k1"));
			assertEquals("New2", pack.get("k2"));

			undo.clear();
			assertFalse(undo.canUndo());
			assertFalse(undo.canRedo());
		} finally {
			pack.shutdown();
		}
	}

	@Test
	void coalescesConsecutiveAutoSavesForSameKeyIntoSingleUndoStep(@TempDir Path tempDir) {
		TranslatorConfig cfg = new TranslatorConfig(tempDir);
		cfg.updateProject("AutoSave-Pack", "eo_uy", "Esperanto", "Worldwide", false, List.of("en_us"));

		TranslationPackManager pack = new TranslationPackManager(tempDir, cfg);
		TranslationUndoManager undo = new TranslationUndoManager();
		try {
			pack.load(true);
			pack.set("block.minecraft.oak_planks", "Meşe");
			undo.recordEdit("block.minecraft.oak_planks", null, "Meşe", true);
			pack.set("block.minecraft.oak_planks", "Meşe Tah");
			undo.recordEdit("block.minecraft.oak_planks", "Meşe", "Meşe Tah", true);
			pack.set("block.minecraft.oak_planks", "Meşe Tahtası");
			undo.recordEdit("block.minecraft.oak_planks", "Meşe Tah", "Meşe Tahtası", true);

			assertEquals(1, undo.undoCount());

			// Single Undo reverts all the way back to null (untranslated)
			undo.undo(pack);
			assertFalse(pack.has("block.minecraft.oak_planks"));

			// Redo restores the full completed string
			undo.redo(pack);
			assertEquals("Meşe Tahtası", pack.get("block.minecraft.oak_planks"));

			// After breakCoalesce(), a subsequent edit starts a new Undo entry
			undo.breakCoalesce();
			pack.set("block.minecraft.oak_planks", "Kverka Tabulo");
			undo.recordEdit("block.minecraft.oak_planks", "Meşe Tahtası", "Kverka Tabulo", true);
			assertEquals(2, undo.undoCount());
		} finally {
			pack.shutdown();
		}
	}
}
