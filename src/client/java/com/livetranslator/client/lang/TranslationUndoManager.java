package com.livetranslator.client.lang;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Session-scoped Undo / Redo stack for translation saves, clears, and batch edits.
 */
public final class TranslationUndoManager {
	public record EditAction(String key, String before, String after) {
	}

	public record UndoEntry(String description, List<EditAction> edits) {
		public String primaryKey() {
			return edits.isEmpty() ? null : edits.getFirst().key();
		}
	}

	private static final int MAX_HISTORY = 200;

	private final Deque<UndoEntry> undoStack = new ArrayDeque<>();
	private final Deque<UndoEntry> redoStack = new ArrayDeque<>();
	private boolean lastEntryCoalesceable = false;

	public synchronized void recordEdit(String key, String before, String after) {
		recordEdit(key, before, after, false);
	}

	/**
	 * Records an edit, optionally coalescing consecutive auto-save snapshots for the same key
	 * into a single Undo step preserving the original pre-edit value.
	 */
	public synchronized void recordEdit(String key, String before, String after, boolean coalesceAutoSave) {
		if (key == null || key.isEmpty()) {
			return;
		}
		String normBefore = normalize(before);
		String normAfter = normalize(after);
		if (Objects.equals(normBefore, normAfter)) {
			if (!coalesceAutoSave) {
				lastEntryCoalesceable = false;
			}
			return;
		}
		if (lastEntryCoalesceable && !undoStack.isEmpty()) {
			UndoEntry top = undoStack.peek();
			if (top != null && top.edits().size() == 1 && key.equals(top.edits().getFirst().key())) {
				String origBefore = top.edits().getFirst().before();
				undoStack.pop();
				if (Objects.equals(origBefore, normAfter)) {
					redoStack.clear();
					lastEntryCoalesceable = false;
					return;
				}
				pushEntry(new UndoEntry(describeSingle(key, origBefore, normAfter),
						List.of(new EditAction(key, origBefore, normAfter))));
				lastEntryCoalesceable = coalesceAutoSave;
				return;
			}
		}
		pushEntry(new UndoEntry(describeSingle(key, normBefore, normAfter),
				List.of(new EditAction(key, normBefore, normAfter))));
		lastEntryCoalesceable = coalesceAutoSave;
	}

	/**
	 * Marks the current editing session boundary (e.g. switching keys or pressing Enter)
	 * so subsequent edits to the same key start a new Undo step.
	 */
	public synchronized void breakCoalesce() {
		lastEntryCoalesceable = false;
	}

	private static String describeSingle(String key, String normBefore, String normAfter) {
		if (normAfter == null) {
			return "Clear " + key;
		}
		if (normBefore == null) {
			return "Translate " + key;
		}
		return "Edit " + key;
	}

	public synchronized void recordBatch(String description, List<EditAction> edits) {
		if (edits == null || edits.isEmpty()) {
			return;
		}
		List<EditAction> filtered = new ArrayList<>(edits.size());
		for (EditAction edit : edits) {
			if (edit == null || edit.key() == null || edit.key().isEmpty()) {
				continue;
			}
			String normBefore = normalize(edit.before());
			String normAfter = normalize(edit.after());
			if (!Objects.equals(normBefore, normAfter)) {
				filtered.add(new EditAction(edit.key(), normBefore, normAfter));
			}
		}
		if (filtered.isEmpty()) {
			return;
		}
		String desc = (description == null || description.isBlank())
				? ("Batch edit (" + filtered.size() + " keys)")
				: description;
		pushEntry(new UndoEntry(desc, List.copyOf(filtered)));
	}

	private void pushEntry(UndoEntry entry) {
		undoStack.push(entry);
		while (undoStack.size() > MAX_HISTORY) {
			undoStack.removeLast();
		}
		redoStack.clear();
		lastEntryCoalesceable = false;
	}

	public synchronized boolean canUndo() {
		return !undoStack.isEmpty();
	}

	public synchronized boolean canRedo() {
		return !redoStack.isEmpty();
	}

	public synchronized int undoCount() {
		return undoStack.size();
	}

	public synchronized int redoCount() {
		return redoStack.size();
	}

	public synchronized void clear() {
		undoStack.clear();
		redoStack.clear();
		lastEntryCoalesceable = false;
	}

	/**
	 * Undoes the most recent edit entry and applies it to {@code pack}.
	 * Returns the undone entry, or null if there is nothing to undo.
	 */
	public synchronized UndoEntry undo(TranslationPackManager pack) {
		if (pack == null || undoStack.isEmpty()) {
			return null;
		}
		lastEntryCoalesceable = false;
		UndoEntry entry = undoStack.pop();
		List<EditAction> edits = entry.edits();
		for (int i = edits.size() - 1; i >= 0; i--) {
			EditAction edit = edits.get(i);
			applyValue(pack, edit.key(), edit.before());
		}
		redoStack.push(entry);
		return entry;
	}

	/**
	 * Redoes the most recently undone edit entry and applies it to {@code pack}.
	 * Returns the redone entry, or null if there is nothing to redo.
	 */
	public synchronized UndoEntry redo(TranslationPackManager pack) {
		if (pack == null || redoStack.isEmpty()) {
			return null;
		}
		lastEntryCoalesceable = false;
		UndoEntry entry = redoStack.pop();
		for (EditAction edit : entry.edits()) {
			applyValue(pack, edit.key(), edit.after());
		}
		undoStack.push(entry);
		return entry;
	}

	private static void applyValue(TranslationPackManager pack, String key, String value) {
		if (value == null || value.isEmpty()) {
			pack.remove(key);
		} else {
			pack.set(key, value);
		}
	}

	private static String normalize(String val) {
		return (val == null || val.isEmpty()) ? null : val;
	}
}
