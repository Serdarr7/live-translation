package com.livetranslator.client.gui;

import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.lang.PlaceholderChecker;
import com.livetranslator.client.lang.ReferenceLanguageManager;
import com.livetranslator.client.lang.TranslationGlossary;
import com.livetranslator.client.lang.TranslationQaChecker;
import com.livetranslator.client.lang.TranslationUndoManager;
import com.livetranslator.client.lang.WidthChecker;
import com.livetranslator.client.mixin.MultiLineEditBoxAccessor;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Whence;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Objects;

/**
 * Compact in-context translation popup opened via hotkey (J) or UI Picker Mode (P).
 * Displays the user's configured reference languages with scrolling, click-to-copy,
 * multi-line editing, undo/redo, placeholder chips, and overflow warning.
 */
public class TranslatePopupScreen extends Screen {
	private static final int SINGLE_INPUT_H = 20;
	private static final int MULTI_INPUT_H = 48;

	private final Screen parent;
	private final List<String> keys;
	private int keyIndex;
	private boolean savedAny = false;
	private boolean multiLineMode = false;
	private boolean syncingInput = false;

	private EditBox inputBox;
	private MultiLineEditBox multiInputBox;
	private Button prevBtn;
	private Button nextBtn;
	private Button scriptBtn;
	private Button flagBtn;

	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;
	private int inputY;
	private int suggestY;

	private TranslationGlossary.Suggestion currentSuggestion;
	private String cachedPlaceholderWarning;
	private TranslationQaChecker.Issue cachedLiveQaIssue;
	private WidthChecker.WidthResult cachedWidthResult = WidthChecker.WidthResult.EMPTY;
	private List<PlaceholderChecker.PlaceholderInfo> currentPlaceholders = List.of();
	private final PlaceholderChipBar placeholderBar = new PlaceholderChipBar();
	private final ReferencePanel referencePanel = new ReferencePanel();

	private String statusNotice = null;
	private long statusNoticeUntilMs = 0L;
	private int lastGlossaryVersion = -1;

	public TranslatePopupScreen(Screen parent, List<String> keys) {
		super(UiText.text("livetranslator.popup.title", "Translate to %s",
				LiveTranslatorClient.packManager.getDisplayLabel()));
		this.parent = parent;
		this.keys = keys;
		this.keyIndex = 0;
	}

	private String currentKey() {
		return keys.get(keyIndex);
	}

	private String getInputValue() {
		if (multiLineMode && multiInputBox != null) {
			return multiInputBox.getValue();
		}
		return inputBox != null ? inputBox.getValue() : "";
	}

	private void setInputValue(String value) {
		String safe = value != null ? value : "";
		if (safe.indexOf('\n') >= 0 && !multiLineMode) {
			setMultiLineMode(true, false);
		}
		this.syncingInput = true;
		try {
			if (multiLineMode && multiInputBox != null) {
				multiInputBox.setValue(safe);
			} else if (inputBox != null) {
				inputBox.setValue(safe);
			}
		} finally {
			this.syncingInput = false;
		}
		refreshSuggestion();
	}

	private void focusActiveInput() {
		if (multiLineMode && multiInputBox != null) {
			if (inputBox != null) {
				inputBox.setFocused(false);
			}
			multiInputBox.setFocused(true);
			this.setFocused(multiInputBox);
		} else if (inputBox != null) {
			if (multiInputBox != null) {
				multiInputBox.setFocused(false);
			}
			inputBox.setFocused(true);
			this.setFocused(inputBox);
		}
	}

	private void insertAtCursor(String token) {
		if (token == null || token.isEmpty()) {
			return;
		}
		if (multiLineMode && multiInputBox != null) {
			((MultiLineEditBoxAccessor) multiInputBox).livetranslator$getTextField().insertText(token);
			focusActiveInput();
			refreshSuggestion();
		} else if (inputBox != null) {
			inputBox.insertText(token);
			focusActiveInput();
			refreshSuggestion();
		}
	}

	private void showNotice(String msg) {
		this.statusNotice = msg;
		this.statusNoticeUntilMs = System.currentTimeMillis() + 2000L;
	}

	private boolean hasUnsavedDraft() {
		String draft = normalizeForSave(getInputValue());
		String saved = normalizeForSave(LiveTranslatorClient.packManager.get(currentKey()));
		return !Objects.equals(draft, saved);
	}

	private static String normalizeForSave(String raw) {
		if (raw == null) {
			return "";
		}
		String normalized = raw.replace("\r\n", "\n").replace("\r", "\n");
		return normalized.isBlank() ? "" : normalized;
	}

	private boolean shouldUseMultiLineForKey(String key) {
		String en = LiveTranslatorClient.refManager.getRaw("en_us", key);
		String existing = LiveTranslatorClient.packManager.get(key);
		return (en != null && en.indexOf('\n') >= 0) || (existing != null && existing.indexOf('\n') >= 0);
	}

	private int effectiveMultiInputH() {
		return Math.min(MULTI_INPUT_H, Math.max(30, this.panelH - 120));
	}

	private void updateEditorLayout() {
		int multiH = effectiveMultiInputH();
		int inputH = multiLineMode ? multiH : SINGLE_INPUT_H;
		this.inputY = this.panelY + this.panelH - 36 - inputH;
		this.suggestY = this.inputY - 28;
		int inputX = this.panelX + 12;
		int inputW = this.panelW - 24;

		if (this.inputBox != null) {
			this.inputBox.setX(inputX);
			this.inputBox.setY(this.inputY);
			this.inputBox.setWidth(inputW);
			this.inputBox.setHeight(SINGLE_INPUT_H);
			this.inputBox.setVisible(!multiLineMode);
			this.inputBox.active = !multiLineMode;
		}
		if (this.multiInputBox != null) {
			this.multiInputBox.setX(inputX);
			this.multiInputBox.setY(this.inputY);
			this.multiInputBox.setWidth(inputW);
			this.multiInputBox.setHeight(multiH);
			this.multiInputBox.setVisible(multiLineMode);
			this.multiInputBox.active = multiLineMode;
		}
	}

	private void setMultiLineMode(boolean enabled, boolean transferText) {
		if (this.multiLineMode == enabled) {
			updateEditorLayout();
			return;
		}
		String current = transferText ? getInputValue() : null;
		this.multiLineMode = enabled;
		updateEditorLayout();
		if (transferText && current != null) {
			String nextVal = enabled ? current : current.replace("\n", " ");
			this.syncingInput = true;
			try {
				if (enabled && multiInputBox != null) {
					multiInputBox.setValue(nextVal);
				} else if (!enabled && inputBox != null) {
					inputBox.setValue(nextVal);
				}
			} finally {
				this.syncingInput = false;
			}
			refreshSuggestion();
		}
		focusActiveInput();
	}

	@Override
	protected void init() {
		String existingText = (this.inputBox != null || this.multiInputBox != null)
				? getInputValue()
				: LiveTranslatorClient.packManager.get(currentKey());
		if (this.inputBox == null && this.multiInputBox == null) {
			this.multiLineMode = shouldUseMultiLineForKey(currentKey());
		}

		this.panelW = Math.min(486, this.width - 24);
		this.panelH = Math.min(344, this.height - 16);
		this.panelX = (this.width - this.panelW) / 2;
		this.panelY = (this.height - this.panelH) / 2;

		int topBtnY = this.panelY + 8;
		int nextRight = this.panelX + this.panelW - 10;

		boolean showScriptToggle = LiveTranslatorClient.refManager.hasAnyTransliteratedLanguage();
		if (showScriptToggle) {
			this.scriptBtn = Button.builder(scriptLabel(), btn -> {
				LiveTranslatorClient.toggleOriginalScript();
				btn.setMessage(scriptLabel());
			}).bounds(nextRight - 74, topBtnY, 74, 18).build();
			this.addRenderableWidget(this.scriptBtn);
			nextRight -= 78;
		} else {
			this.scriptBtn = null;
		}

		int flagBtnX = nextRight - 56;
		this.flagBtn = Button.builder(flagLabel(), btn -> {
			LiveTranslatorClient.packManager.toggleFlag(currentKey());
			btn.setMessage(flagLabel());
			focusActiveInput();
		}).bounds(flagBtnX, topBtnY, 56, 18).build();
		this.addRenderableWidget(this.flagBtn);

		if (keys.size() > 1) {
			this.nextBtn = Button.builder(Component.literal(">"), btn -> switchKey(keyIndex + 1))
					.bounds(flagBtnX - 22, topBtnY, 18, 18).build();
			this.prevBtn = Button.builder(Component.literal("<"), btn -> switchKey(keyIndex - 1))
					.bounds(flagBtnX - 44, topBtnY, 18, 18).build();
			this.addRenderableWidget(this.prevBtn);
			this.addRenderableWidget(this.nextBtn);
			updateNavButtons();
		}

		String targetLabel = LiveTranslatorClient.packManager.getDisplayLabel();
		int inputW = this.panelW - 24;
		int singleY = this.panelY + this.panelH - 36 - SINGLE_INPUT_H;
		int multiY = this.panelY + this.panelH - 36 - MULTI_INPUT_H;

		this.inputBox = new EditBox(this.font, this.panelX + 12, singleY, inputW, SINGLE_INPUT_H,
				UiText.text("livetranslator.editor.input_label", "%s translation", targetLabel));
		this.inputBox.setMaxLength(8192);
		this.inputBox.setHint(UiText.text("livetranslator.editor.input_hint", "Type translation..."));
		this.inputBox.setResponder(s -> {
			if (!syncingInput && !multiLineMode) {
				refreshSuggestion();
			}
		});
		this.addRenderableWidget(this.inputBox);

		this.multiInputBox = MultiLineEditBox.builder()
				.setX(this.panelX + 12)
				.setY(multiY)
				.setShowBackground(false)
				.setPlaceholder(UiText.text("livetranslator.editor.input_hint", "Type translation..."))
				.build(this.font, inputW, MULTI_INPUT_H,
						UiText.text("livetranslator.editor.multiline_label", "%s multi-line translation", targetLabel));
		this.multiInputBox.setValueListener(s -> {
			if (!syncingInput && multiLineMode) {
				refreshSuggestion();
			}
		});
		this.addRenderableWidget(this.multiInputBox);

		updateEditorLayout();
		this.lastGlossaryVersion = LiveTranslatorClient.glossary != null ? LiveTranslatorClient.glossary.getVersion() : -1;
		setInputValue(existingText != null ? existingText : "");
		focusActiveInput();

		int btnY = this.panelY + this.panelH - 29;
		int bx = this.panelX + 12;
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.save", "Save"), btn -> saveAndClose())
				.bounds(bx, btnY, 64, 20).build());
		bx += 68;
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.clear", "Clear"), btn -> clearCurrent())
				.bounds(bx, btnY, 50, 20).build());
		bx += 54;
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.popup.in_browser", "In Browser"), btn -> {
			saveCurrent();
			this.minecraft.gui.setScreen(new TranslationBrowserScreen(this.parent, currentKey()));
		}).bounds(bx, btnY, 76, 20).build());

		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.cancel", "Cancel"), btn -> closeToParent())
				.bounds(this.panelX + this.panelW - 68, btnY, 56, 20).build());
	}

	private static String resolveKeyNamespace(String key) {
		if (key == null || key.isEmpty()) {
			return ReferenceLanguageManager.VANILLA_NAMESPACE;
		}
		if (LiveTranslatorClient.refManager != null && LiveTranslatorClient.refManager.isLoaded()) {
			String ns = LiveTranslatorClient.refManager.resolveNamespace(key);
			if (ns != null && !ns.isEmpty()) {
				return ns;
			}
		}
		if (LiveTranslatorClient.packManager != null) {
			return LiveTranslatorClient.packManager.getNamespaceForKey(key);
		}
		return ReferenceLanguageManager.VANILLA_NAMESPACE;
	}

	private Component scriptLabel() {
		return LiveTranslatorClient.isShowOriginalScript()
				? UiText.text("livetranslator.script.both", "Script: Both")
				: UiText.text("livetranslator.script.latin", "Script: Latin");
	}

	private Component flagLabel() {
		boolean flagged = LiveTranslatorClient.packManager.isFlagged(currentKey());
		return flagged
				? UiText.text("livetranslator.flag.flagged", "Flagged")
				: UiText.text("livetranslator.flag.flag", "Flag");
	}

	private void updateNavButtons() {
		if (prevBtn != null) {
			prevBtn.active = keyIndex > 0;
		}
		if (nextBtn != null) {
			nextBtn.active = keyIndex < keys.size() - 1;
		}
	}

	private void switchKey(int newIndex) {
		if (newIndex < 0 || newIndex >= keys.size() || newIndex == keyIndex) {
			return;
		}
		saveCurrent();
		this.keyIndex = newIndex;
		this.referencePanel.resetScroll();
		boolean needMulti = shouldUseMultiLineForKey(currentKey());
		setMultiLineMode(needMulti, false);
		String existing = LiveTranslatorClient.packManager.get(currentKey());
		setInputValue(existing != null ? existing : "");
		if (this.flagBtn != null) {
			this.flagBtn.setMessage(flagLabel());
		}
		focusActiveInput();
		updateNavButtons();
	}

	private void refreshSuggestion() {
		String en = LiveTranslatorClient.refManager.getRaw("en_us", currentKey());
		String val = getInputValue();
		this.cachedPlaceholderWarning = PlaceholderChecker.check(en, val);
		this.currentPlaceholders = PlaceholderChecker.describe(en, val);
		this.cachedWidthResult = (this.font != null)
				? WidthChecker.check(en, val, this.font::width)
				: WidthChecker.WidthResult.EMPTY;
		boolean identicalToEn = TranslationQaChecker.isIdenticalToEnglish(en, val);
		this.cachedLiveQaIssue = (this.font != null)
				? TranslationQaChecker.firstIssuePrecomputed(
						currentKey(), en, val,
						this.cachedPlaceholderWarning,
						this.cachedWidthResult,
						identicalToEn,
						LiveTranslatorClient.packManager.getIgnoredIdenticalKeys())
				: null;
		this.currentSuggestion = (LiveTranslatorClient.glossary != null)
				? LiveTranslatorClient.glossary.suggest(en, val)
				: null;
	}

	private void applySuggestion() {
		if (this.currentSuggestion != null) {
			setInputValue(this.currentSuggestion.text());
			focusActiveInput();
		}
	}

	private void clearCurrent() {
		String key = currentKey();
		String prev = LiveTranslatorClient.packManager.get(key);
		if (prev != null && !prev.isEmpty()) {
			LiveTranslatorClient.packManager.remove(key);
			LiveTranslatorClient.undoManager.recordEdit(key, prev, null);
			LiveTranslatorClient.rebuildGlossary();
			this.savedAny = true;
			showNotice(UiText.str("livetranslator.notice.cleared", "Cleared (Ctrl+Z to undo)"));
		}
		setInputValue("");
		focusActiveInput();
	}

	private void saveCurrent() {
		String key = currentKey();
		String val = normalizeForSave(getInputValue());
		String prev = LiveTranslatorClient.packManager.get(key);
		if (val.isEmpty()) {
			if (prev != null) {
				LiveTranslatorClient.packManager.remove(key);
				LiveTranslatorClient.undoManager.recordEdit(key, prev, null);
				LiveTranslatorClient.rebuildGlossary();
				this.savedAny = true;
			}
		} else if (!val.equals(prev)) {
			LiveTranslatorClient.packManager.set(key, val);
			LiveTranslatorClient.undoManager.recordEdit(key, prev, val);
			LiveTranslatorClient.rebuildGlossary();
			this.savedAny = true;
		}
	}

	private void performUndo() {
		String key = currentKey();
		if (hasUnsavedDraft()) {
			String saved = LiveTranslatorClient.packManager.get(key);
			setInputValue(saved != null ? saved : "");
			showNotice(UiText.str("livetranslator.notice.reverted_draft", "Reverted unsaved draft"));
			focusActiveInput();
			return;
		}
		TranslationUndoManager.UndoEntry entry = LiveTranslatorClient.undoManager.undo(LiveTranslatorClient.packManager);
		if (entry == null) {
			showNotice(UiText.str("livetranslator.notice.nothing_to_undo", "Nothing to undo"));
			return;
		}
		LiveTranslatorClient.rebuildGlossary();
		this.savedAny = true;
		String targetKey = entry.primaryKey();
		if (targetKey != null && !targetKey.equals(currentKey())) {
			int idx = keys.indexOf(targetKey);
			if (idx >= 0) {
				this.keyIndex = idx;
				this.referencePanel.resetScroll();
				updateNavButtons();
			}
		}
		String restored = LiveTranslatorClient.packManager.get(currentKey());
		if (restored != null && restored.indexOf('\n') >= 0) {
			setMultiLineMode(true, false);
		}
		setInputValue(restored != null ? restored : "");
		if (this.flagBtn != null) {
			this.flagBtn.setMessage(flagLabel());
		}
		showNotice(UiText.str("livetranslator.notice.undid", "Undid: %s", entry.description()));
		focusActiveInput();
	}

	private void performRedo() {
		TranslationUndoManager.UndoEntry entry = LiveTranslatorClient.undoManager.redo(LiveTranslatorClient.packManager);
		if (entry == null) {
			showNotice(UiText.str("livetranslator.notice.nothing_to_redo", "Nothing to redo"));
			return;
		}
		LiveTranslatorClient.rebuildGlossary();
		this.savedAny = true;
		String targetKey = entry.primaryKey();
		if (targetKey != null && !targetKey.equals(currentKey())) {
			int idx = keys.indexOf(targetKey);
			if (idx >= 0) {
				this.keyIndex = idx;
				this.referencePanel.resetScroll();
				updateNavButtons();
			}
		}
		String reapplied = LiveTranslatorClient.packManager.get(currentKey());
		if (reapplied != null && reapplied.indexOf('\n') >= 0) {
			setMultiLineMode(true, false);
		}
		setInputValue(reapplied != null ? reapplied : "");
		if (this.flagBtn != null) {
			this.flagBtn.setMessage(flagLabel());
		}
		showNotice(UiText.str("livetranslator.notice.redid", "Redid: %s", entry.description()));
		focusActiveInput();
	}

	private void saveAndClose() {
		saveCurrent();
		closeToParent();
	}

	private void closeToParent() {
		if (this.parent != null) {
			this.minecraft.gui.setScreen(this.parent);
			if (this.savedAny) {
				try {
					this.parent.resize(this.width, this.height);
				} catch (Exception ignored) {
				}
			}
		} else {
			this.minecraft.gui.setScreen(null);
		}
	}

	@Override
	public void tick() {
		super.tick();
		TranslationGlossary glossary = LiveTranslatorClient.glossary;
		if (glossary != null) {
			int gVer = glossary.getVersion();
			if (gVer != this.lastGlossaryVersion) {
				this.lastGlossaryVersion = gVer;
				refreshSuggestion();
			}
		}
	}

	@Override
	protected void setInitialFocus() {
		focusActiveInput();
	}

	@Override
	public void onClose() {
		closeToParent();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int keyCode = event.key();
		if (event.hasControlDown() && !event.hasAltDown()) {
			if (keyCode == InputConstants.KEY_Z) {
				if (event.hasShiftDown()) {
					performRedo();
				} else {
					performUndo();
				}
				return true;
			}
			if (keyCode == InputConstants.KEY_Y) {
				performRedo();
				return true;
			}
			if (keyCode == InputConstants.KEY_M) {
				setMultiLineMode(!this.multiLineMode, true);
				return true;
			}
		}
		// Enter = Save & Close, Shift+Enter = New line (unless a Button like Cancel/Clear has focus)
		if ((keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER)
				&& !(this.getFocused() instanceof Button)) {
			if (event.hasShiftDown()) {
				if (!this.multiLineMode && this.inputBox != null) {
					int cursor = this.inputBox.getCursorPosition();
					String cur = this.inputBox.getValue();
					int pos = Math.max(0, Math.min(cursor, cur.length()));
					String withNewline = cur.substring(0, pos) + "\n" + cur.substring(pos);
					setMultiLineMode(true, false);
					setInputValue(withNewline);
					((MultiLineEditBoxAccessor) multiInputBox).livetranslator$getTextField()
							.seekCursor(Whence.ABSOLUTE, pos + 1);
					focusActiveInput();
				} else {
					insertAtCursor("\n");
				}
				return true;
			}
			saveAndClose();
			return true;
		}
		if (event.isEscape()) {
			// ESC consistently discards unsaved draft text cleanly (matching Cancel)
			closeToParent();
			return true;
		}
		if (event.isCycleFocus() && this.currentSuggestion != null && !event.hasShiftDown()) {
			applySuggestion();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.isLeftMouse()) {
			double mx = event.x();
			double my = event.y();
			if (this.referencePanel.mouseClicked(mx, my, copied -> {
				setInputValue(copied);
				showNotice(UiText.str("livetranslator.notice.copied_ref", "Copied reference to editor"));
				focusActiveInput();
			})) {
				return true;
			}
			if (this.currentSuggestion != null
					&& mx >= panelX + 12 && mx <= panelX + panelW - 12
					&& my >= suggestY && my <= suggestY + 14) {
				applySuggestion();
				return true;
			}
			if (this.currentSuggestion == null && !this.currentPlaceholders.isEmpty()
					&& this.placeholderBar.handleClick(mx, my, this::insertAtCursor)) {
				focusActiveInput();
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (event.isLeftMouse() && this.referencePanel.mouseDragged(event.y())) {
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (this.referencePanel.mouseReleased()) {
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (this.referencePanel.mouseScrolled(mouseX, mouseY, verticalAmount)) {
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public boolean isPauseScreen() {
		return parent == null || parent.isPauseScreen();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		if (this.parent != null) {
			this.parent.extractRenderState(graphics);
		}
		graphics.fill(0, 0, this.width, this.height, 0xA8000000);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		boolean isFlagged = LiveTranslatorClient.packManager.isFlagged(currentKey());
		String targetLabel = LiveTranslatorClient.packManager.getDisplayLabel();
		int mx = graphics.mouseX();
		int my = graphics.mouseY();

		// Panel card
		graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xF2151821);
		graphics.outline(panelX, panelY, panelW, panelH, isFlagged ? 0xFFFFB74D : 0xFF3E6B5B);
		// Header bar
		graphics.fill(panelX + 1, panelY + 1, panelX + panelW - 1, panelY + 32, isFlagged ? 0xFF2B2418 : 0xFF1E2430);

		String keyLabel = currentKey();
		String keyNs = resolveKeyNamespace(keyLabel);
		boolean isModKey = keyNs != null && !ReferenceLanguageManager.VANILLA_NAMESPACE.equals(keyNs);
		int reservedRight = (this.scriptBtn != null ? 78 : 0) + 60 + (keys.size() > 1 ? 48 : 0);
		int maxTitleW = Math.max(70, panelW - reservedRight - 16);
		String displayKey = font.plainSubstrByWidth(keyLabel, maxTitleW);
		graphics.text(font, displayKey, panelX + 12, panelY + 8, isFlagged ? 0xFFFFD54F : 0xFF7CE8B5);
		String sub = keys.size() > 1
				? UiText.str("livetranslator.popup.subtitle_multi", "Key %s/%s  |  %s",
						keyIndex + 1, keys.size(), targetLabel)
				: UiText.str("livetranslator.popup.title", "Translate to %s", targetLabel);
		if (isModKey) {
			String nsName = LiveTranslatorClient.refManager != null
					? LiveTranslatorClient.refManager.getNamespaceDisplayName(keyNs)
					: keyNs;
			sub += "  ·  [" + nsName + "]";
		}
		if (isFlagged) {
			sub += "  [" + UiText.str("livetranslator.flag.tag", "FLAGGED") + "]";
		}
		graphics.text(font, font.plainSubstrByWidth(sub, maxTitleW), panelX + 12, panelY + 20,
				isFlagged ? 0xFFFFB74D : (isModKey ? 0xFF8FD3FF : 0xFF9AA6B8));

		// Wrapped & scrollable reference languages area
		int refX = panelX + 12;
		int refW = panelW - 24;
		int refY = panelY + 38;
		boolean hasHelperBar = (currentSuggestion != null) || !currentPlaceholders.isEmpty();
		int maxRefBottom = hasHelperBar ? (suggestY - 4) : (inputY - 16);
		this.referencePanel.render(graphics, font, refX, refY, refW, Math.max(0, maxRefBottom - refY),
				mx, my, this.width, currentKey(), LiveTranslatorClient.refManager);

		// Glossary auto-suggest bar or clickable placeholder chip bar
		if (currentSuggestion != null) {
			this.placeholderBar.clear();
			int sx = panelX + 12;
			int sw = panelW - 24;
			graphics.fill(sx, suggestY, sx + sw, suggestY + 14, currentSuggestion.exactMatch() ? 0xFF19352A : 0xFF182A2E);
			graphics.outline(sx, suggestY, sw, 14, currentSuggestion.exactMatch() ? 0xFF56D693 : 0xFF3E7A75);
			String badge = UiText.str("livetranslator.glossary.suggest_badge", "Tab · %s: ", currentSuggestion.badge());
			graphics.text(font, badge, sx + 5, suggestY + 3, currentSuggestion.exactMatch() ? 0xFF7CE8B5 : 0xFF80CBC4);
			String cand = font.plainSubstrByWidth(currentSuggestion.text(), sw - font.width(badge) - 10);
			graphics.text(font, cand, sx + 5 + font.width(badge), suggestY + 3, 0xFFE8FFF3);
		} else if (!currentPlaceholders.isEmpty()) {
			this.placeholderBar.render(graphics, font, panelX + 12, suggestY, panelW - 24, mx, my, currentPlaceholders);
		} else {
			this.placeholderBar.clear();
		}

		// Target label, unsaved tag, overflow badge & placeholder warning
		int labelY = inputY - 12;
		String labelPrefix = targetLabel + ":";
		graphics.text(font, labelPrefix, panelX + 12, labelY, 0xFF7CE8B5);
		int leftEnd = panelX + 12 + font.width(labelPrefix) + 6;
		if (hasUnsavedDraft()) {
			String unsaved = "• " + UiText.str("livetranslator.editor.unsaved", "unsaved");
			graphics.text(font, unsaved, leftEnd, labelY, 0xFFFFD54F);
			leftEnd += font.width(unsaved) + 6;
		} else if (statusNotice != null && System.currentTimeMillis() < statusNoticeUntilMs) {
			String shown = font.plainSubstrByWidth(statusNotice, Math.max(40, panelX + panelW - 12 - leftEnd - 64));
			graphics.text(font, shown, leftEnd, labelY, 0xFF8FD3FF);
			leftEnd += font.width(shown) + 6;
		}

		int rightCursor = panelX + panelW - 12;
		int availRight = Math.max(0, rightCursor - leftEnd);
		int badgeW = WidthBadge.renderRightAligned(graphics, font, rightCursor, labelY, availRight, mx, my, cachedWidthResult);
		if (badgeW > 0) {
			rightCursor -= badgeW + 6;
		}

		String warning = this.cachedPlaceholderWarning;
		int warnColor = 0xFFFFB74D;
		if (warning == null && this.cachedLiveQaIssue != null
				&& this.cachedLiveQaIssue.type() != TranslationQaChecker.IssueType.WIDTH) {
			warning = this.cachedLiveQaIssue.detail();
			warnColor = this.cachedLiveQaIssue.type().fgColor();
		}
		if (warning != null && rightCursor - leftEnd > 40) {
			String wText = font.plainSubstrByWidth("⚠ " + warning, rightCursor - leftEnd);
			int wWidth = font.width(wText);
			graphics.text(font, wText, rightCursor - wWidth, labelY, warnColor);
		}

		// Sleek dark themed frame behind MultiLineEditBox when active
		if (this.multiLineMode && this.multiInputBox != null && this.multiInputBox.isVisible()) {
			int bx = this.multiInputBox.getX();
			int by = this.multiInputBox.getY();
			int bw = this.multiInputBox.getWidth();
			int bh = this.multiInputBox.getHeight();
			boolean focused = this.multiInputBox.isFocused();
			graphics.fill(bx, by, bx + bw, by + bh, 0xFF0E121A);
			graphics.outline(bx, by, bw, bh, focused ? 0xFF7CE8B5 : 0xFF36455E);
		}

		super.extractRenderState(graphics);
	}
}
