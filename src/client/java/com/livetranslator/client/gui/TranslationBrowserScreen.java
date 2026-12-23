package com.livetranslator.client.gui;

import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.lang.BrowserSearchHelper;
import com.livetranslator.client.lang.PlaceholderChecker;
import com.livetranslator.client.lang.ReferenceLanguageManager;
import com.livetranslator.client.lang.TranslationCategory;
import com.livetranslator.client.lang.TranslationGlossary;
import com.livetranslator.client.lang.TranslationPackManager;
import com.livetranslator.client.lang.TranslationQaChecker;
import com.livetranslator.client.lang.TranslationUndoManager;
import com.livetranslator.client.lang.WidthChecker;
import com.livetranslator.client.mixin.MultiLineEditBoxAccessor;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Whence;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Full-screen searchable translation browser & progress tracker.
 */
public class TranslationBrowserScreen extends Screen {
	private enum StatusFilter {
		ALL("livetranslator.filter.all", "Filter: All"),
		UNTRANSLATED("livetranslator.filter.untranslated", "Filter: Untranslated"),
		TRANSLATED("livetranslator.filter.translated", "Filter: Translated"),
		FLAGGED("livetranslator.filter.flagged", "Filter: Flagged"),
		ISSUES("livetranslator.filter.issues", "Filter: Issues");

		final String translationKey;
		final String fallback;

		StatusFilter(String translationKey, String fallback) {
			this.translationKey = translationKey;
			this.fallback = fallback;
		}

		Component labelComponent() {
			return UiText.text(translationKey, fallback);
		}

		StatusFilter next() {
			return values()[(ordinal() + 1) % values().length];
		}
	}

	private record SearchScope(String id, String shortLabel) {
	}

	private record NamespaceOption(String id, String label, String shortLabel, String subtitle, int totalKeys, boolean preset) {
	}

	private static final String SCOPE_ALL = "*all";
	private static final String SCOPE_TARGET = "*target";
	private static final String SCOPE_KEYS = "*keys";

	private static final String NS_VANILLA = ReferenceLanguageManager.VANILLA_NAMESPACE;
	private static final String NS_ALL_MODS = "*mods";
	private static final String NS_ALL = "*all";

	private static final int HEADER_H = 30;
	private static final int SIDEBAR_W = 136;
	private static final int SIDEBAR_NS_TOP = HEADER_H + 5;
	private static final int SIDEBAR_NS_H = 20;
	private static final int CAT_TOP_Y = SIDEBAR_NS_TOP + SIDEBAR_NS_H + 8;
	private static final int NS_DROP_ROW_H = 18;
	private static final int SIDEBAR_FOOTER_H = 46;
	private static final int ROW_H = 18;
	private static final int CAT_ROW_H = 16;
	private static final int SINGLE_INPUT_H = 20;
	private static final int MULTI_INPUT_H = 50;
	private static final int ACTION_BUTTONS_W = 94; // Save (46) + gap (4) + Clear (44)
	private static final long AUTO_SAVE_IDLE_MS = 600L;

	private final Screen parent;
	private final String initialKey;

	private EditBox searchBox;
	private EditBox editBox;
	private MultiLineEditBox multiEditBox;
	private Button searchAccentsBtn;
	private Button searchScopeBtn;
	private Button statusBtn;
	private Button previewBtn;
	private Button scriptBtn;
	private Button glossaryBtn;
	private Button findReplaceBtn;

	private TranslationCategory activeCategory = TranslationCategory.ALL;
	private StatusFilter statusFilter = StatusFilter.ALL;
	private String activeNamespace = NS_VANILLA;
	private ReferenceLanguageManager.MergedKeyIndex keyIndex;
	private List<NamespaceOption> namespaceOptions = List.of();
	private final Map<String, Integer> namespaceDoneCounts = new HashMap<>();
	private boolean namespaceDropdownOpen = false;
	private int namespaceDropdownScroll = 0;
	private int nsDropX;
	private int nsDropY;
	private int nsDropW;
	private int nsDropH;
	private int scopedFlaggedCount = 0;
	private List<TranslationCategory> visibleCategories = TranslationCategory.ordered();

	private String searchScopeId = SCOPE_ALL;
	private boolean searchMatchDiacritics = false;
	private List<SearchScope> searchScopes = List.of();
	private String lastSearch = "";
	private long draftDirtySinceMs = 0L;

	private final List<String> filteredKeys = new ArrayList<>();
	private final Map<TranslationCategory, int[]> categoryStats = new EnumMap<>(TranslationCategory.class);
	private int selectedIndex = -1;
	private int listScroll = 0;
	private int catScroll = 0;
	private boolean savedAny = false;
	private boolean multiLineMode = false;
	private boolean syncingInput = false;

	// Layout coordinates
	private int filterY;
	private int listX;
	private int listY;
	private int listW;
	private int listH;
	private int editorY;
	private int editorH;
	private int inputY;
	private int suggestY;
	private int headerButtonsLeftX;
	private int helpBadgeX;
	private int helpBadgeY;
	private int helpBadgeW;

	// Inline Flag & Ignore-Same-as-EN pill hitboxes in editor header
	private int flagPillX;
	private int flagPillY;
	private int flagPillW;
	private int flagPillH;
	private int ignorePillX;
	private int ignorePillY;
	private int ignorePillW;
	private int ignorePillH;

	private TranslationGlossary.Suggestion currentSuggestion;
	private String cachedPlaceholderWarning;
	private TranslationQaChecker.Issue cachedLiveQaIssue;
	private boolean cachedIdenticalToEnglish = false;
	private WidthChecker.WidthResult cachedWidthResult = WidthChecker.WidthResult.EMPTY;
	private final Map<String, Optional<TranslationQaChecker.Issue>> qaIssueCache = new HashMap<>();
	private final Map<String, String> targetFoldedCache = new HashMap<>();
	private List<PlaceholderChecker.PlaceholderInfo> currentPlaceholders = List.of();
	private final PlaceholderChipBar placeholderBar = new PlaceholderChipBar();
	private final ReferencePanel referencePanel = new ReferencePanel();
	private final ScrollbarHelper listScrollbar = new ScrollbarHelper();
	private final ScrollbarHelper catScrollbar = new ScrollbarHelper();
	private final ScrollbarHelper namespaceScrollbar = new ScrollbarHelper();
	private int lastPrewarmVersion = -1;
	private int lastGlossaryVersion = -1;

	private String statusNotice = null;
	private long statusNoticeUntilMs = 0L;
	private String pendingNotice = null;

	public TranslationBrowserScreen(Screen parent, String initialKey) {
		super(UiText.text("livetranslator.browser.title", "Live Translator Browser"));
		this.parent = parent;
		this.initialKey = initialKey;
	}

	public Screen getParent() {
		return this.parent;
	}

	public void onExternalPackModified(String notice) {
		this.savedAny = true;
		this.qaIssueCache.clear();
		this.targetFoldedCache.clear();
		this.pendingNotice = notice;
	}

	/**
	 * Called by ProjectSettingsScreen when Apply is clicked while returning to this Browser,
	 * preserving navigation & search state when only metadata or reference languages changed.
	 */
	public void onProjectConfigApplied(boolean packOrLangChanged) {
		this.qaIssueCache.clear();
		this.targetFoldedCache.clear();
		this.namespaceDropdownOpen = false;
		this.referencePanel.clear();
		if (packOrLangChanged) {
			this.activeNamespace = NS_VANILLA;
			this.activeCategory = TranslationCategory.ALL;
			this.statusFilter = StatusFilter.ALL;
			this.lastSearch = "";
			this.searchBox = null;
			this.filteredKeys.clear();
			this.selectedIndex = -1;
			this.listScroll = 0;
			this.catScroll = 0;
		}
	}

	private String getInputValue() {
		if (multiLineMode && multiEditBox != null) {
			return multiEditBox.getValue();
		}
		return editBox != null ? editBox.getValue() : "";
	}

	private void setInputValue(String value) {
		String safe = value != null ? value : "";
		if (safe.indexOf('\n') >= 0 && !multiLineMode) {
			setMultiLineMode(true, false);
		}
		this.syncingInput = true;
		try {
			if (multiLineMode && multiEditBox != null) {
				multiEditBox.setValue(safe);
			} else if (editBox != null) {
				editBox.setValue(safe);
			}
		} finally {
			this.syncingInput = false;
		}
		this.draftDirtySinceMs = 0L;
		refreshSuggestion();
	}

	private boolean isEditorFocused() {
		return (editBox != null && this.getFocused() == editBox)
				|| (multiEditBox != null && this.getFocused() == multiEditBox);
	}

	private void focusActiveEditor() {
		if (multiLineMode && multiEditBox != null) {
			if (editBox != null) {
				editBox.setFocused(false);
			}
			multiEditBox.setFocused(true);
			this.setFocused(multiEditBox);
		} else if (editBox != null) {
			if (multiEditBox != null) {
				multiEditBox.setFocused(false);
			}
			editBox.setFocused(true);
			this.setFocused(editBox);
		}
	}

	private void insertAtCursor(String token) {
		if (token == null || token.isEmpty()) {
			return;
		}
		if (multiLineMode && multiEditBox != null) {
			((MultiLineEditBoxAccessor) multiEditBox).livetranslator$getTextField().insertText(token);
			this.draftDirtySinceMs = System.currentTimeMillis();
			focusActiveEditor();
			refreshSuggestion();
		} else if (editBox != null) {
			editBox.insertText(token);
			this.draftDirtySinceMs = System.currentTimeMillis();
			focusActiveEditor();
			refreshSuggestion();
		}
	}

	private void showNotice(String msg) {
		this.statusNotice = msg;
		this.statusNoticeUntilMs = System.currentTimeMillis() + 2400L;
	}

	private static String normalizeForSave(String raw) {
		if (raw == null) {
			return "";
		}
		String normalized = raw.replace("\r\n", "\n").replace("\r", "\n");
		return normalized.isBlank() ? "" : normalized;
	}

	private boolean hasUnsavedDraft() {
		String key = currentSelectedKey();
		if (key == null) {
			return false;
		}
		String draft = normalizeForSave(getInputValue());
		String saved = normalizeForSave(LiveTranslatorClient.packManager.get(key));
		return !Objects.equals(draft, saved);
	}

	private boolean shouldUseMultiLineForKey(String key) {
		if (key == null) {
			return false;
		}
		String en = LiveTranslatorClient.refManager.getRaw("en_us", key);
		String existing = LiveTranslatorClient.packManager.get(key);
		return (en != null && en.indexOf('\n') >= 0) || (existing != null && existing.indexOf('\n') >= 0);
	}

	private int effectiveMultiInputH() {
		return Math.min(MULTI_INPUT_H, Math.max(30, this.editorH - 76));
	}

	private void updateEditorLayout() {
		int multiH = effectiveMultiInputH();
		int inputH = multiLineMode ? multiH : SINGLE_INPUT_H;
		this.inputY = this.editorY + this.editorH - 6 - inputH;
		this.suggestY = this.inputY - 18;
		int inputW = Math.max(100, this.listW - ACTION_BUTTONS_W - 18);

		if (this.editBox != null) {
			this.editBox.setX(this.listX + 6);
			this.editBox.setY(this.editorY + this.editorH - 6 - SINGLE_INPUT_H);
			this.editBox.setWidth(inputW);
			this.editBox.setHeight(SINGLE_INPUT_H);
			this.editBox.setVisible(!multiLineMode);
			this.editBox.active = !multiLineMode;
		}
		if (this.multiEditBox != null) {
			this.multiEditBox.setX(this.listX + 6);
			this.multiEditBox.setY(this.editorY + this.editorH - 6 - multiH);
			this.multiEditBox.setWidth(inputW);
			this.multiEditBox.setHeight(multiH);
			this.multiEditBox.setVisible(multiLineMode);
			this.multiEditBox.active = multiLineMode;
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
				if (enabled && multiEditBox != null) {
					multiEditBox.setValue(nextVal);
				} else if (!enabled && editBox != null) {
					editBox.setValue(nextVal);
				}
			} finally {
				this.syncingInput = false;
			}
			if (!nextVal.equals(current)) {
				this.draftDirtySinceMs = System.currentTimeMillis();
			}
			refreshSuggestion();
		}
	}

	private void toggleCurrentFlag() {
		String key = currentSelectedKey();
		if (key == null) {
			return;
		}
		boolean nowFlagged = LiveTranslatorClient.packManager.toggleFlag(key);
		if (keyMatchesActiveNamespace(key)) {
			this.scopedFlaggedCount = Math.max(0, this.scopedFlaggedCount + (nowFlagged ? 1 : -1));
		}
		if (statusFilter == StatusFilter.FLAGGED) {
			pruneFilteredPreservingPosition(key);
		}
		focusActiveEditor();
	}

	private void toggleCurrentSameAsEnIgnored() {
		String key = currentSelectedKey();
		if (key == null) {
			return;
		}
		boolean nowIgnored = LiveTranslatorClient.packManager.toggleSameAsEnIgnored(key);
		this.qaIssueCache.remove(key);
		refreshSuggestion();
		showNotice(nowIgnored
				? UiText.str("livetranslator.qa.notice_ignored_en", "Ignored 'Same as EN' for this key")
				: UiText.str("livetranslator.qa.notice_restored_en", "Restored 'Same as EN' check"));
		if (statusFilter == StatusFilter.ISSUES) {
			pruneFilteredPreservingPosition(key);
		}
		focusActiveEditor();
	}

	private void pruneFilteredPreservingPosition(String key) {
		int oldIdx = this.selectedIndex;
		int oldScroll = this.listScroll;
		populateFilteredKeys();
		if (filteredKeys.isEmpty()) {
			clearSelectionForEmptyList();
			return;
		}
		int stillAt = filteredKeys.indexOf(key);
		if (stillAt >= 0) {
			this.selectedIndex = stillAt;
		} else {
			this.selectedIndex = Math.max(0, Math.min(oldIdx, filteredKeys.size() - 1));
		}
		this.listScroll = oldScroll;
		ensureSelectedVisible();
		syncEditBox();
	}

	@Override
	protected void init() {
		LiveTranslatorClient.ensureReferencesLoaded(this.minecraft);

		this.filterY = HEADER_H + 6;
		this.listX = SIDEBAR_W + 6;
		this.listY = this.filterY + 24;
		this.listW = Math.max(180, this.width - this.listX - 6);
		int maxEditorH = Math.max(100, this.height - this.listY - 46);
		this.editorH = Math.min(Math.min(194, maxEditorH), Math.max(100, this.height / 2 - 4));
		this.editorY = this.height - this.editorH - 4;
		this.listH = Math.max(36, this.editorY - this.listY - 6);

		// Header right buttons (compact widths on narrow windows so title & buttons never overlap)
		boolean compactHeader = this.width < 480;
		int btnGap = compactHeader ? 2 : 4;
		int closeW = compactHeader ? 38 : 44;
		int settingsW = compactHeader ? 48 : 54;
		int exportW = compactHeader ? 42 : 46;
		int reloadW = compactHeader ? 42 : 46;
		int scriptW = compactHeader ? 64 : 72;
		int previewW = compactHeader ? 66 : 76;

		int rx = this.width - 6;
		rx -= closeW;
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.close", "Close"), btn -> onClose())
				.bounds(rx, 5, closeW, 20).build());
		rx -= (settingsW + btnGap);
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.settings", "Settings"), btn -> {
			saveCurrent();
			this.minecraft.gui.setScreen(new ProjectSettingsScreen(this, false));
		}).bounds(rx, 5, settingsW, 20).build());
		rx -= (exportW + btnGap);
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.export", "Export"), btn -> {
			saveCurrent();
			this.minecraft.gui.setScreen(new ExportPackScreen(this));
		}).bounds(rx, 5, exportW, 20).build());
		rx -= (reloadW + btnGap);
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.reload", "Reload"), btn -> {
			LiveTranslatorClient.packManager.load(LiveTranslatorClient.config.isConfigured());
			LiveTranslatorClient.syncPinnedGlossary();
			LiveTranslatorClient.reloadReferences(this.minecraft);
			this.qaIssueCache.clear();
			this.targetFoldedCache.clear();
			this.namespaceDropdownOpen = false;
			this.referencePanel.clear();
			this.clearWidgets();
			this.init();
		}).bounds(rx, 5, reloadW, 20).build());
		if (LiveTranslatorClient.refManager.hasAnyTransliteratedLanguage()) {
			rx -= (scriptW + btnGap);
			this.scriptBtn = Button.builder(scriptLabel(), btn -> {
				LiveTranslatorClient.toggleOriginalScript();
				btn.setMessage(scriptLabel());
			}).bounds(rx, 5, scriptW, 20).build();
			this.addRenderableWidget(this.scriptBtn);
		} else {
			this.scriptBtn = null;
		}
		rx -= (previewW + btnGap);
		this.previewBtn = Button.builder(previewLabel(), btn -> {
			LiveTranslatorClient.packManager.togglePreview();
			btn.setMessage(previewLabel());
			this.savedAny = true;
		}).bounds(rx, 5, previewW, 20).build();
		this.addRenderableWidget(this.previewBtn);
		this.headerButtonsLeftX = rx;

		// Filter bar + Accents toggle + Search Language Scope + Status Filter + Shortcuts [?] badge
		String targetLabel = LiveTranslatorClient.packManager.getDisplayLabel();
		rebuildSearchScopes();
		SearchScope activeScope = currentSearchScope();
		boolean veryCompactBar = this.listW < 330;
		boolean compactBar = this.listW < 420;
		int barGap = veryCompactBar ? 3 : 5;
		this.helpBadgeW = veryCompactBar ? 16 : 20;
		int accentsW = veryCompactBar ? 28 : (compactBar ? 34 : 76);
		int scopeW = veryCompactBar ? 48 : 62;
		int statusW = veryCompactBar ? 84 : 108;
		int fixedBarW = accentsW + scopeW + statusW + this.helpBadgeW + barGap * 4;
		int searchW = Math.max(40, this.listW - fixedBarW);
		String prevSearch = (this.searchBox != null) ? this.searchBox.getValue() : this.lastSearch;
		this.searchBox = new EditBox(this.font, this.listX, this.filterY, searchW, 18,
				UiText.text("livetranslator.browser.search_label", "Search"));
		this.searchBox.setMaxLength(128);
		this.searchBox.setValue(prevSearch);
		this.searchBox.setHint(UiText.text("livetranslator.browser.search_hint", "Search..."));
		this.searchBox.setResponder(s -> {
			if (!s.equals(this.lastSearch)) {
				saveCurrent();
				this.lastSearch = s;
				this.listScroll = 0;
				rebuildFilteredList(currentSelectedKey());
			}
		});
		this.addRenderableWidget(this.searchBox);

		int accentsX = this.listX + searchW + barGap;
		this.searchAccentsBtn = Button.builder(searchAccentsLabel(compactBar), btn -> {
			saveCurrent();
			this.searchMatchDiacritics = !this.searchMatchDiacritics;
			btn.setMessage(searchAccentsLabel(compactBar));
			this.listScroll = 0;
			rebuildFilteredList(currentSelectedKey());
		}).bounds(accentsX, this.filterY - 1, accentsW, 20).build();
		this.addRenderableWidget(this.searchAccentsBtn);

		int scopeX = accentsX + accentsW + barGap;
		this.searchScopeBtn = Button.builder(
						UiText.text("livetranslator.browser.scope_btn", "In: %s", activeScope.shortLabel()), btn -> {
			saveCurrent();
			cycleSearchScope();
			SearchScope next = currentSearchScope();
			btn.setMessage(UiText.text("livetranslator.browser.scope_btn", "In: %s", next.shortLabel()));
			this.listScroll = 0;
			rebuildFilteredList(currentSelectedKey());
		}).bounds(scopeX, this.filterY - 1, scopeW, 20).build();
		this.addRenderableWidget(this.searchScopeBtn);

		int statusX = scopeX + scopeW + barGap;
		this.statusBtn = Button.builder(statusFilter.labelComponent(), btn -> {
			saveCurrent();
			this.statusFilter = this.statusFilter.next();
			btn.setMessage(this.statusFilter.labelComponent());
			this.listScroll = 0;
			rebuildFilteredList(currentSelectedKey());
		}).bounds(statusX, this.filterY - 1, statusW, 20).build();
		this.addRenderableWidget(this.statusBtn);

		this.helpBadgeX = statusX + statusW + barGap;
		this.helpBadgeY = this.filterY - 1;

		// Bottom editor panel widgets: wide input box + compact Save & Clear buttons
		int bottomBtnY = this.editorY + this.editorH - 26;
		int inputW = Math.max(100, this.listW - ACTION_BUTTONS_W - 18);
		this.editBox = new EditBox(this.font, this.listX + 6, bottomBtnY, inputW, SINGLE_INPUT_H,
				UiText.text("livetranslator.editor.input_label", "%s translation", targetLabel));
		this.editBox.setMaxLength(8192);
		this.editBox.setHint(UiText.text("livetranslator.editor.input_hint", "Type translation..."));
		this.editBox.setResponder(s -> {
			if (!syncingInput && !multiLineMode) {
				this.draftDirtySinceMs = System.currentTimeMillis();
				refreshSuggestion();
			}
		});
		this.addRenderableWidget(this.editBox);

		int multiH = effectiveMultiInputH();
		this.multiEditBox = MultiLineEditBox.builder()
				.setX(this.listX + 6)
				.setY(this.editorY + this.editorH - 6 - multiH)
				.setShowBackground(false)
				.setPlaceholder(UiText.text("livetranslator.editor.input_hint", "Type translation..."))
				.build(this.font, inputW, multiH,
						UiText.text("livetranslator.editor.multiline_label", "%s multi-line translation", targetLabel));
		this.multiEditBox.setValueListener(s -> {
			if (!syncingInput && multiLineMode) {
				this.draftDirtySinceMs = System.currentTimeMillis();
				refreshSuggestion();
			}
		});
		this.addRenderableWidget(this.multiEditBox);

		int bx = this.listX + 6 + inputW + 6;
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.save", "Save"), btn -> saveCurrent())
				.bounds(bx, bottomBtnY, 46, 20).build());
		bx += 50;
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.clear", "Clear"), btn -> clearCurrent())
				.bounds(bx, bottomBtnY, 44, 20).build());

		// Sidebar footer tools: Pinned Glossary + Batch Find & Replace
		int toolsY = this.height - SIDEBAR_FOOTER_H + 3;
		int pinnedCount = LiveTranslatorClient.packManager.pinnedTermCount();
		Component glossaryLabel = pinnedCount > 0
				? UiText.text("livetranslator.browser.glossary_count", "Glossary (%s)", pinnedCount)
				: UiText.text("livetranslator.browser.glossary", "Glossary");
		this.glossaryBtn = Button.builder(glossaryLabel, btn -> {
			saveCurrent();
			this.minecraft.gui.setScreen(new GlossaryScreen(this));
		}).bounds(4, toolsY, SIDEBAR_W - 8, 18).build();
		this.addRenderableWidget(this.glossaryBtn);

		this.findReplaceBtn = Button.builder(
						UiText.text("livetranslator.browser.find_replace", "Find & Replace"), btn -> {
			saveCurrent();
			this.minecraft.gui.setScreen(new FindReplaceScreen(this));
		}).bounds(4, toolsY + 21, SIDEBAR_W - 8, 18).build();
		this.addRenderableWidget(this.findReplaceBtn);

		this.qaIssueCache.clear();
		this.namespaceDropdownOpen = false;
		rebuildKeyIndex();
		rebuildNamespaceOptions();
		if (this.initialKey != null && this.selectedIndex < 0) {
			String initNs = this.keyIndex.namespaceOf(this.initialKey);
			if (initNs != null && !initNs.equals(this.activeNamespace) && hasNamespaceOption(initNs)) {
				this.activeNamespace = initNs;
			}
		}
		updateEditorLayout();
		recomputeStats();
		this.lastPrewarmVersion = LiveTranslatorClient.refManager.getPrewarmVersion();
		this.lastGlossaryVersion = LiveTranslatorClient.glossary != null ? LiveTranslatorClient.glossary.getVersion() : -1;
		rebuildFilteredList(this.initialKey != null && this.selectedIndex < 0 ? this.initialKey : currentSelectedKey());
		if (this.pendingNotice != null) {
			showNotice(this.pendingNotice);
			this.pendingNotice = null;
			focusActiveEditor();
		} else if (this.searchBox != null) {
			this.searchBox.setFocused(true);
			this.setFocused(this.searchBox);
		}
	}

	@Override
	public void tick() {
		super.tick();
		ReferenceLanguageManager refs = LiveTranslatorClient.refManager;
		if (refs != null) {
			int ver = refs.getPrewarmVersion();
			if (ver != this.lastPrewarmVersion) {
				this.lastPrewarmVersion = ver;
				if (!this.lastSearch.isBlank()) {
					rebuildFilteredList(currentSelectedKey());
				}
			}
		}
		TranslationGlossary glossary = LiveTranslatorClient.glossary;
		if (glossary != null) {
			int gVer = glossary.getVersion();
			if (gVer != this.lastGlossaryVersion) {
				this.lastGlossaryVersion = gVer;
				refreshSuggestion();
			}
		}
		// Auto-save non-blank edits automatically after a short typing pause (coalescing Undo per key)
		if (this.draftDirtySinceMs > 0L
				&& System.currentTimeMillis() - this.draftDirtySinceMs >= AUTO_SAVE_IDLE_MS) {
			this.draftDirtySinceMs = 0L;
			if (!normalizeForSave(getInputValue()).isEmpty()) {
				saveCurrent(true);
			}
		}
	}

	@Override
	public void removed() {
		saveCurrent();
		super.removed();
	}

	@Override
	protected void setInitialFocus() {
		if (this.searchBox != null) {
			this.searchBox.setFocused(true);
			this.setFocused(this.searchBox);
		}
	}

	private Component previewLabel() {
		return LiveTranslatorClient.packManager.isPreviewEnabled()
				? UiText.text("livetranslator.preview.on", "Preview: ON")
				: UiText.text("livetranslator.preview.off", "Preview: OFF");
	}

	private Component scriptLabel() {
		return LiveTranslatorClient.isShowOriginalScript()
				? UiText.text("livetranslator.script.both", "Script: Both")
				: UiText.text("livetranslator.script.latin", "Script: Latin");
	}

	private Component searchAccentsLabel(boolean compact) {
		if (compact) {
			return Component.literal(searchMatchDiacritics ? "ê≠e" : "ê=e");
		}
		return searchMatchDiacritics
				? UiText.text("livetranslator.accents.on", "Accents: ON")
				: UiText.text("livetranslator.accents.off", "Accents: OFF");
	}

	private String currentSelectedKey() {
		if (selectedIndex >= 0 && selectedIndex < filteredKeys.size()) {
			return filteredKeys.get(selectedIndex);
		}
		return null;
	}

	private void rebuildKeyIndex() {
		ReferenceLanguageManager refs = LiveTranslatorClient.refManager;
		TranslationPackManager pack = LiveTranslatorClient.packManager;
		List<String> extras = new ArrayList<>(pack.all().keySet());
		if (this.initialKey != null && !this.initialKey.isEmpty()) {
			extras.add(this.initialKey);
		}
		this.keyIndex = refs.buildMergedKeyIndex(extras, pack::getNamespaceForKey);
	}

	private void rebuildNamespaceOptions() {
		if (this.keyIndex == null) {
			rebuildKeyIndex();
		}
		List<NamespaceOption> options = new ArrayList<>();
		List<ReferenceLanguageManager.NamespaceInfo> discovered = this.keyIndex.namespaces();

		int vanillaCount = this.keyIndex.keysForNamespace(NS_VANILLA).size();
		options.add(new NamespaceOption(NS_VANILLA,
				UiText.str("livetranslator.namespace.vanilla_full", "Vanilla (minecraft)"),
				UiText.str("livetranslator.namespace.vanilla", "Vanilla"),
				NS_VANILLA, vanillaCount, true));

		int modNamespaceCount = 0;
		for (ReferenceLanguageManager.NamespaceInfo info : discovered) {
			if (!info.isVanilla()) {
				modNamespaceCount++;
			}
		}
		if (modNamespaceCount > 0) {
			options.add(new NamespaceOption(NS_ALL_MODS,
					UiText.str("livetranslator.namespace.all_mods", "All Mods"),
					UiText.str("livetranslator.namespace.all_mods", "All Mods"),
					modNamespaceCount == 1
							? UiText.str("livetranslator.export.mod_one", "1 mod")
							: UiText.str("livetranslator.export.mod_many", "%s mods", modNamespaceCount),
					this.keyIndex.modKeys().size(), true));
			options.add(new NamespaceOption(NS_ALL,
					UiText.str("livetranslator.namespace.all_full", "All Namespaces"),
					UiText.str("livetranslator.namespace.all", "All"),
					UiText.str("livetranslator.namespace.vanilla_and_mods", "Vanilla + Mods"),
					this.keyIndex.allKeys().size(), true));
			for (ReferenceLanguageManager.NamespaceInfo info : discovered) {
				if (!info.isVanilla()) {
					options.add(new NamespaceOption(info.id(), info.displayName(), info.displayName(),
							info.id(), info.keyCount(), false));
				}
			}
		}

		this.namespaceOptions = options;
		if (!hasNamespaceOption(this.activeNamespace)) {
			this.activeNamespace = NS_VANILLA;
		}
	}

	private boolean hasNamespaceOption(String id) {
		if (id == null) {
			return false;
		}
		for (NamespaceOption opt : this.namespaceOptions) {
			if (opt.id().equals(id)) {
				return true;
			}
		}
		return false;
	}

	private NamespaceOption currentNamespaceOption() {
		for (NamespaceOption opt : this.namespaceOptions) {
			if (opt.id().equals(this.activeNamespace)) {
				return opt;
			}
		}
		return new NamespaceOption(NS_VANILLA, "Vanilla (minecraft)", "Vanilla", NS_VANILLA, 0, true);
	}

	private List<String> getActiveNamespaceKeys() {
		if (this.keyIndex == null) {
			rebuildKeyIndex();
		}
		if (NS_ALL.equals(this.activeNamespace)) {
			return this.keyIndex.allKeys();
		}
		if (NS_ALL_MODS.equals(this.activeNamespace)) {
			return this.keyIndex.modKeys();
		}
		return this.keyIndex.keysForNamespace(this.activeNamespace);
	}

	private boolean keyMatchesActiveNamespace(String key) {
		if (key == null) {
			return false;
		}
		if (NS_ALL.equals(this.activeNamespace)) {
			return true;
		}
		String ns = this.keyIndex != null
				? this.keyIndex.namespaceOf(key)
				: NS_VANILLA;
		if (NS_ALL_MODS.equals(this.activeNamespace)) {
			return !NS_VANILLA.equals(ns);
		}
		return this.activeNamespace.equals(ns);
	}

	private void selectNamespace(String namespaceId) {
		if (namespaceId == null || !hasNamespaceOption(namespaceId)) {
			return;
		}
		this.namespaceDropdownOpen = false;
		if (namespaceId.equals(this.activeNamespace)) {
			return;
		}
		saveCurrent();
		this.activeNamespace = namespaceId;
		this.listScroll = 0;
		this.catScroll = 0;
		recomputeStats();
		rebuildFilteredList(null);
	}

	private void recomputeStats() {
		if (this.keyIndex == null) {
			rebuildKeyIndex();
		}
		categoryStats.clear();
		namespaceDoneCounts.clear();
		TranslationPackManager pack = LiveTranslatorClient.packManager;

		// Count translated keys per namespace for the namespace dropdown
		int allDone = 0;
		int modDone = 0;
		for (String key : this.keyIndex.allKeys()) {
			if (pack.has(key)) {
				allDone++;
				String ns = this.keyIndex.namespaceOf(key);
				namespaceDoneCounts.merge(ns, 1, Integer::sum);
				if (!NS_VANILLA.equals(ns)) {
					modDone++;
				}
			}
		}
		namespaceDoneCounts.put(NS_ALL, allDone);
		namespaceDoneCounts.put(NS_ALL_MODS, modDone);

		// Compute category stats + flagged count for the currently selected namespace scope
		for (TranslationCategory cat : TranslationCategory.ordered()) {
			categoryStats.put(cat, new int[]{0, 0});
		}
		int[] allCounts = categoryStats.get(TranslationCategory.ALL);
		int[] potionCounts = categoryStats.get(TranslationCategory.POTION);
		int flaggedInScope = 0;
		for (String key : getActiveNamespaceKeys()) {
			boolean translated = pack.has(key);
			if (pack.isFlagged(key)) {
				flaggedInScope++;
			}
			allCounts[1]++;
			if (translated) {
				allCounts[0]++;
			}
			TranslationCategory primary = TranslationCategory.primaryFor(key);
			int[] primaryCounts = categoryStats.get(primary);
			primaryCounts[1]++;
			if (translated) {
				primaryCounts[0]++;
			}
			if (primary == TranslationCategory.ITEM && TranslationCategory.POTION.matches(key)) {
				potionCounts[1]++;
				if (translated) {
					potionCounts[0]++;
				}
			}
		}
		this.scopedFlaggedCount = flaggedInScope;

		List<TranslationCategory> visible = new ArrayList<>();
		for (TranslationCategory cat : TranslationCategory.ordered()) {
			if (cat == TranslationCategory.ALL || categoryStats.get(cat)[1] > 0) {
				visible.add(cat);
			}
		}
		this.visibleCategories = visible;
		if (!this.visibleCategories.contains(this.activeCategory)) {
			this.activeCategory = TranslationCategory.ALL;
			this.catScroll = 0;
		}
	}

	private void updateStatsForKey(String key, boolean wasTranslated, boolean isTranslated) {
		if (key == null || wasTranslated == isTranslated) {
			return;
		}
		int delta = isTranslated ? 1 : -1;
		String ns = this.keyIndex != null ? this.keyIndex.namespaceOf(key) : NS_VANILLA;
		namespaceDoneCounts.merge(ns, delta, (a, b) -> Math.max(0, a + b));
		namespaceDoneCounts.merge(NS_ALL, delta, (a, b) -> Math.max(0, a + b));
		if (!NS_VANILLA.equals(ns)) {
			namespaceDoneCounts.merge(NS_ALL_MODS, delta, (a, b) -> Math.max(0, a + b));
		}

		if (!keyMatchesActiveNamespace(key)) {
			return;
		}
		adjustCategoryCount(TranslationCategory.ALL, delta);
		TranslationCategory primary = TranslationCategory.primaryFor(key);
		adjustCategoryCount(primary, delta);
		if (primary == TranslationCategory.ITEM && TranslationCategory.POTION.matches(key)) {
			adjustCategoryCount(TranslationCategory.POTION, delta);
		}
	}

	private void adjustCategoryCount(TranslationCategory cat, int delta) {
		int[] counts = categoryStats.get(cat);
		if (counts != null) {
			counts[0] = Math.max(0, Math.min(counts[1], counts[0] + delta));
		}
	}

	private void rebuildSearchScopes() {
		List<SearchScope> list = new ArrayList<>();
		list.add(new SearchScope(SCOPE_ALL, UiText.str("livetranslator.scope.all", "All")));

		TranslationPackManager pack = LiveTranslatorClient.packManager;
		String targetCode = pack.getLanguageCode();
		String targetShort = targetCode.contains("_")
				? targetCode.substring(0, targetCode.indexOf('_')).toUpperCase(Locale.ROOT)
				: targetCode.toUpperCase(Locale.ROOT);
		if (targetShort.length() > 4) {
			targetShort = targetShort.substring(0, 4);
		}
		list.add(new SearchScope(SCOPE_TARGET, targetShort));

		for (ReferenceLanguageManager.RefLang ref : LiveTranslatorClient.refManager.getActiveLanguages()) {
			list.add(new SearchScope(ref.code(), ref.shortLabel()));
		}
		list.add(new SearchScope(SCOPE_KEYS, UiText.str("livetranslator.scope.keys", "Keys")));

		this.searchScopes = list;
		boolean valid = false;
		for (SearchScope s : list) {
			if (s.id().equals(this.searchScopeId)) {
				valid = true;
				break;
			}
		}
		if (!valid) {
			this.searchScopeId = SCOPE_ALL;
		}
	}

	private SearchScope currentSearchScope() {
		for (SearchScope s : this.searchScopes) {
			if (s.id().equals(this.searchScopeId)) {
				return s;
			}
		}
		return new SearchScope(SCOPE_ALL, "All");
	}

	private void cycleSearchScope() {
		if (this.searchScopes.isEmpty()) {
			this.searchScopeId = SCOPE_ALL;
			return;
		}
		int idx = 0;
		for (int i = 0; i < this.searchScopes.size(); i++) {
			if (this.searchScopes.get(i).id().equals(this.searchScopeId)) {
				idx = i;
				break;
			}
		}
		this.searchScopeId = this.searchScopes.get((idx + 1) % this.searchScopes.size()).id();
	}

	private void populateFilteredKeys() {
		filteredKeys.clear();
		String q = this.lastSearch.trim().toLowerCase(Locale.ROOT);
		String qMatch = this.searchMatchDiacritics ? q : BrowserSearchHelper.foldDiacriticsLower(q);
		TranslationPackManager pack = LiveTranslatorClient.packManager;
		ReferenceLanguageManager refs = LiveTranslatorClient.refManager;
		boolean keyIdQuery = BrowserSearchHelper.isKeyIdQuery(q);

		List<String> rank3 = qMatch.isEmpty() ? null : new ArrayList<>();
		List<String> rank2 = qMatch.isEmpty() ? null : new ArrayList<>();
		List<String> rank1 = qMatch.isEmpty() ? null : new ArrayList<>();

		for (String key : getActiveNamespaceKeys()) {
			if (!activeCategory.matches(key)) {
				continue;
			}
			boolean hasTrans = pack.has(key);
			if (statusFilter == StatusFilter.UNTRANSLATED && hasTrans) {
				continue;
			}
			if (statusFilter == StatusFilter.TRANSLATED && !hasTrans) {
				continue;
			}
			if (statusFilter == StatusFilter.FLAGGED && !pack.isFlagged(key)) {
				continue;
			}
			if (statusFilter == StatusFilter.ISSUES && (!hasTrans || getQaIssue(key) == null)) {
				continue;
			}
			if (qMatch.isEmpty()) {
				filteredKeys.add(key);
			} else {
				int rank = scoreQueryMatch(key, qMatch, keyIdQuery, refs, pack);
				if (rank >= 3) {
					rank3.add(key);
				} else if (rank == 2) {
					rank2.add(key);
				} else if (rank == 1) {
					rank1.add(key);
				}
			}
		}

		if (!qMatch.isEmpty()) {
			filteredKeys.addAll(rank3);
			filteredKeys.addAll(rank2);
			filteredKeys.addAll(rank1);
		}
	}

	private void clearSelectionForEmptyList() {
		selectedIndex = -1;
		listScroll = 0;
		cachedPlaceholderWarning = null;
		cachedLiveQaIssue = null;
		cachedIdenticalToEnglish = false;
		cachedWidthResult = WidthChecker.WidthResult.EMPTY;
		currentSuggestion = null;
		currentPlaceholders = List.of();
		placeholderBar.clear();
		referencePanel.clear();
		setMultiLineMode(false, false);
		setInputValue("");
	}

	private void rebuildFilteredList(String keepKey) {
		populateFilteredKeys();
		if (filteredKeys.isEmpty()) {
			clearSelectionForEmptyList();
			return;
		}
		int found = (keepKey != null) ? filteredKeys.indexOf(keepKey) : -1;
		selectedIndex = found >= 0 ? found : 0;
		ensureSelectedVisible();
		syncEditBox();
	}

	private String getTargetFolded(String key, String target) {
		String cached = this.targetFoldedCache.get(key);
		if (cached != null) {
			return cached;
		}
		String folded = BrowserSearchHelper.foldDiacriticsLower(target.toLowerCase(Locale.ROOT));
		this.targetFoldedCache.put(key, folded);
		return folded;
	}

	private int scoreQueryMatch(String key, String qMatch, boolean keyIdQuery,
								ReferenceLanguageManager refs, TranslationPackManager pack) {
		boolean matchAccents = this.searchMatchDiacritics;
		if (SCOPE_KEYS.equals(this.searchScopeId)) {
			return BrowserSearchHelper.matchRank(refs.getKeyLower(key), qMatch, matchAccents);
		}
		if (SCOPE_TARGET.equals(this.searchScopeId)) {
			String target = pack.get(key);
			if (target == null || target.isEmpty()) {
				return 0;
			}
			return matchAccents
					? BrowserSearchHelper.matchRank(target.toLowerCase(Locale.ROOT), qMatch, true)
					: BrowserSearchHelper.matchRank(getTargetFolded(key, target), qMatch, true);
		}
		if (!SCOPE_ALL.equals(this.searchScopeId)) {
			String hay = matchAccents ? refs.getRawLower(this.searchScopeId, key) : refs.getRawFolded(this.searchScopeId, key);
			int best = BrowserSearchHelper.matchRank(hay, qMatch, true);
			String tr = matchAccents
					? refs.getTransliteratedLowerIfCached(this.searchScopeId, key)
					: refs.getTransliteratedFoldedIfCached(this.searchScopeId, key);
			if (tr != null) {
				best = Math.max(best, BrowserSearchHelper.matchRank(tr, qMatch, true));
			}
			return best;
		}

		int best = 0;
		String target = pack.get(key);
		if (target != null && !target.isEmpty()) {
			String hay = matchAccents ? target.toLowerCase(Locale.ROOT) : getTargetFolded(key, target);
			best = Math.max(best, BrowserSearchHelper.matchRank(hay, qMatch, true));
			if (best == 3) {
				return 3;
			}
		}
		String enHay = matchAccents ? refs.getRawLower("en_us", key) : refs.getRawFolded("en_us", key);
		if (!enHay.isEmpty()) {
			best = Math.max(best, BrowserSearchHelper.matchRank(enHay, qMatch, true));
			if (best == 3) {
				return 3;
			}
		}
		for (ReferenceLanguageManager.RefLang ref : refs.getActiveLanguages()) {
			if (!"en_us".equals(ref.code())) {
				String rawHay = matchAccents ? refs.getRawLower(ref.code(), key) : refs.getRawFolded(ref.code(), key);
				if (!rawHay.isEmpty()) {
					best = Math.max(best, BrowserSearchHelper.matchRank(rawHay, qMatch, true));
					if (best == 3) {
						return 3;
					}
				}
			}
			if (ref.transliterated()) {
				String trHay = matchAccents
						? refs.getTransliteratedLowerIfCached(ref.code(), key)
						: refs.getTransliteratedFoldedIfCached(ref.code(), key);
				if (trHay != null) {
					best = Math.max(best, BrowserSearchHelper.matchRank(trHay, qMatch, true));
					if (best == 3) {
						return 3;
					}
				}
			}
		}
		if (keyIdQuery || enHay.isEmpty()) {
			best = Math.max(best, BrowserSearchHelper.matchRank(refs.getKeyLower(key), qMatch, matchAccents));
		}
		return best;
	}

	private void syncEditBox() {
		if (editBox == null && multiEditBox == null) {
			return;
		}
		this.referencePanel.resetScroll();
		String key = currentSelectedKey();
		if (key == null) {
			setMultiLineMode(false, false);
			setInputValue("");
		} else {
			boolean needMulti = shouldUseMultiLineForKey(key);
			setMultiLineMode(needMulti, false);
			String val = LiveTranslatorClient.packManager.get(key);
			setInputValue(val != null ? val : "");
		}
	}

	private TranslationQaChecker.Issue getQaIssue(String key) {
		if (key == null || this.font == null) {
			return null;
		}
		Optional<TranslationQaChecker.Issue> cached = qaIssueCache.get(key);
		if (cached != null) {
			return cached.orElse(null);
		}
		TranslationPackManager pack = LiveTranslatorClient.packManager;
		String tr = pack.get(key);
		if (tr == null || tr.isBlank()) {
			qaIssueCache.put(key, Optional.empty());
			return null;
		}
		String en = LiveTranslatorClient.refManager.getRaw("en_us", key);
		TranslationQaChecker.Issue issue = TranslationQaChecker.firstIssue(
				key, en, tr, this.font::width, pack.getIgnoredIdenticalKeys());
		qaIssueCache.put(key, Optional.ofNullable(issue));
		return issue;
	}

	private void refreshSuggestion() {
		String key = currentSelectedKey();
		if (key == null) {
			this.currentSuggestion = null;
			this.cachedPlaceholderWarning = null;
			this.cachedLiveQaIssue = null;
			this.cachedIdenticalToEnglish = false;
			this.cachedWidthResult = WidthChecker.WidthResult.EMPTY;
			this.currentPlaceholders = List.of();
			return;
		}
		String en = LiveTranslatorClient.refManager.getRaw("en_us", key);
		String val = getInputValue();
		this.cachedPlaceholderWarning = PlaceholderChecker.check(en, val);
		this.currentPlaceholders = PlaceholderChecker.describe(en, val);
		this.cachedWidthResult = (this.font != null)
				? WidthChecker.check(en, val, this.font::width)
				: WidthChecker.WidthResult.EMPTY;
		this.cachedIdenticalToEnglish = TranslationQaChecker.isIdenticalToEnglish(en, val);
		this.cachedLiveQaIssue = (this.font != null)
				? TranslationQaChecker.firstIssuePrecomputed(
						key, en, val,
						this.cachedPlaceholderWarning,
						this.cachedWidthResult,
						this.cachedIdenticalToEnglish,
						LiveTranslatorClient.packManager.getIgnoredIdenticalKeys())
				: null;
		this.currentSuggestion = (LiveTranslatorClient.glossary != null)
				? LiveTranslatorClient.glossary.suggest(en, val)
				: null;
	}

	private void applySuggestion() {
		if (this.currentSuggestion != null) {
			setInputValue(this.currentSuggestion.text());
			this.draftDirtySinceMs = System.currentTimeMillis();
			focusActiveEditor();
		}
	}

	private void ensureSelectedVisible() {
		if (selectedIndex < 0) {
			return;
		}
		int visibleRows = Math.max(1, listH / ROW_H);
		if (selectedIndex < listScroll) {
			listScroll = selectedIndex;
		} else if (selectedIndex >= listScroll + visibleRows) {
			listScroll = selectedIndex - visibleRows + 1;
		}
		int maxScroll = Math.max(0, filteredKeys.size() - visibleRows);
		listScroll = Math.max(0, Math.min(listScroll, maxScroll));
	}

	private void clearCurrent() {
		String key = currentSelectedKey();
		if (key == null) {
			return;
		}
		LiveTranslatorClient.undoManager.breakCoalesce();
		String prev = LiveTranslatorClient.packManager.get(key);
		boolean wasTranslated = prev != null && !prev.isEmpty();
		if (wasTranslated) {
			LiveTranslatorClient.packManager.remove(key);
			LiveTranslatorClient.undoManager.recordEdit(key, prev, null);
			LiveTranslatorClient.rebuildGlossary();
			this.qaIssueCache.remove(key);
			this.targetFoldedCache.remove(key);
			this.savedAny = true;
			updateStatsForKey(key, true, false);
			showNotice(UiText.str("livetranslator.notice.cleared", "Cleared (Ctrl+Z to undo)"));
			if (statusFilter == StatusFilter.TRANSLATED || statusFilter == StatusFilter.ISSUES) {
				pruneFilteredPreservingPosition(key);
				focusActiveEditor();
				return;
			}
		}
		setInputValue("");
		focusActiveEditor();
	}

	private void saveCurrent() {
		saveCurrent(false);
	}

	private void saveCurrent(boolean coalesceAutoSave) {
		this.draftDirtySinceMs = 0L;
		String key = currentSelectedKey();
		if (key == null) {
			return;
		}
		String val = normalizeForSave(getInputValue());
		String prev = LiveTranslatorClient.packManager.get(key);
		boolean wasTranslated = prev != null && !prev.isEmpty();
		if (val.isEmpty()) {
			if (prev != null) {
				LiveTranslatorClient.packManager.remove(key);
				LiveTranslatorClient.undoManager.recordEdit(key, prev, null, coalesceAutoSave);
				LiveTranslatorClient.rebuildGlossary();
				this.qaIssueCache.remove(key);
				this.targetFoldedCache.remove(key);
				savedAny = true;
				updateStatsForKey(key, wasTranslated, false);
			}
		} else if (!val.equals(prev)) {
			LiveTranslatorClient.packManager.set(key, val);
			LiveTranslatorClient.undoManager.recordEdit(key, prev, val, coalesceAutoSave);
			LiveTranslatorClient.rebuildGlossary();
			this.qaIssueCache.remove(key);
			this.targetFoldedCache.remove(key);
			savedAny = true;
			updateStatsForKey(key, wasTranslated, true);
		}
		if (!coalesceAutoSave) {
			LiveTranslatorClient.undoManager.breakCoalesce();
		}
	}

	private void saveAndNext() {
		String prevKey = currentSelectedKey();
		int oldIdx = selectedIndex;
		int oldScroll = listScroll;
		saveCurrent(false);
		if ((statusFilter == StatusFilter.UNTRANSLATED
				|| statusFilter == StatusFilter.TRANSLATED
				|| statusFilter == StatusFilter.ISSUES) && prevKey != null) {
			populateFilteredKeys();
			if (filteredKeys.isEmpty()) {
				clearSelectionForEmptyList();
			} else {
				int stillAt = filteredKeys.indexOf(prevKey);
				if (stillAt >= 0) {
					// Entry was unchanged / still matches filter: advance to the next row instead of getting stuck
					selectedIndex = (stillAt + 1 < filteredKeys.size()) ? (stillAt + 1) : stillAt;
				} else {
					selectedIndex = Math.max(0, Math.min(oldIdx, filteredKeys.size() - 1));
				}
				listScroll = oldScroll;
				ensureSelectedVisible();
				syncEditBox();
			}
		} else if (selectedIndex >= 0 && selectedIndex + 1 < filteredKeys.size()) {
			selectedIndex++;
			ensureSelectedVisible();
			syncEditBox();
		}
		focusActiveEditor();
	}

	private void selectIndex(int idx) {
		if (idx < 0 || idx >= filteredKeys.size()) {
			return;
		}
		if (idx != selectedIndex) {
			saveCurrent();
			selectedIndex = idx;
			ensureSelectedVisible();
			syncEditBox();
		}
		focusActiveEditor();
	}

	private void performUndo() {
		if (hasUnsavedDraft()) {
			String key = currentSelectedKey();
			String saved = key != null ? LiveTranslatorClient.packManager.get(key) : null;
			setInputValue(saved != null ? saved : "");
			showNotice(UiText.str("livetranslator.notice.reverted_draft", "Reverted unsaved draft"));
			focusActiveEditor();
			return;
		}
		TranslationUndoManager.UndoEntry entry = LiveTranslatorClient.undoManager.undo(LiveTranslatorClient.packManager);
		if (entry == null) {
			showNotice(UiText.str("livetranslator.notice.nothing_to_undo", "Nothing to undo"));
			return;
		}
		applyUndoOrRedoResult(entry, true);
	}

	private void performRedo() {
		TranslationUndoManager.UndoEntry entry = LiveTranslatorClient.undoManager.redo(LiveTranslatorClient.packManager);
		if (entry == null) {
			showNotice(UiText.str("livetranslator.notice.nothing_to_redo", "Nothing to redo"));
			return;
		}
		applyUndoOrRedoResult(entry, false);
	}

	private void applyUndoOrRedoResult(TranslationUndoManager.UndoEntry entry, boolean isUndo) {
		for (TranslationUndoManager.EditAction edit : entry.edits()) {
			boolean beforeHas = edit.before() != null && !edit.before().isEmpty();
			boolean afterHas = edit.after() != null && !edit.after().isEmpty();
			if (isUndo) {
				updateStatsForKey(edit.key(), afterHas, beforeHas);
			} else {
				updateStatsForKey(edit.key(), beforeHas, afterHas);
			}
		}
		LiveTranslatorClient.rebuildGlossary();
		this.qaIssueCache.clear();
		this.targetFoldedCache.clear();
		this.savedAny = true;

		String prevSelectedKey = currentSelectedKey();
		String targetKey = entry.primaryKey();
		if (targetKey != null && !keyMatchesActiveNamespace(targetKey)) {
			String keyNs = this.keyIndex != null
					? this.keyIndex.namespaceOf(targetKey)
					: LiveTranslatorClient.refManager.resolveNamespace(targetKey);
			if (keyNs != null && hasNamespaceOption(keyNs)) {
				this.activeNamespace = keyNs;
			} else if (hasNamespaceOption(NS_ALL)) {
				this.activeNamespace = NS_ALL;
			}
			recomputeStats();
			rebuildFilteredList(targetKey);
		} else if (statusFilter == StatusFilter.UNTRANSLATED
				|| statusFilter == StatusFilter.TRANSLATED
				|| statusFilter == StatusFilter.ISSUES) {
			rebuildFilteredList(matchesActiveCategoryAndSearch(targetKey) ? targetKey : prevSelectedKey);
		}
		if (targetKey != null) {
			int idx = filteredKeys.indexOf(targetKey);
			if (idx < 0 && statusFilter != StatusFilter.ALL && matchesActiveCategoryAndSearch(targetKey)) {
				statusFilter = StatusFilter.ALL;
				if (statusBtn != null) {
					statusBtn.setMessage(statusFilter.labelComponent());
				}
				rebuildFilteredList(targetKey);
				idx = filteredKeys.indexOf(targetKey);
			}
			if (idx >= 0) {
				selectedIndex = idx;
				ensureSelectedVisible();
			}
		}
		syncEditBox();
		showNotice(isUndo
				? UiText.str("livetranslator.notice.undid", "Undid: %s", entry.description())
				: UiText.str("livetranslator.notice.redid", "Redid: %s", entry.description()));
		focusActiveEditor();
	}

	private boolean matchesActiveCategoryAndSearch(String key) {
		if (key == null || !activeCategory.matches(key)) {
			return false;
		}
		String q = this.lastSearch.trim().toLowerCase(Locale.ROOT);
		if (q.isEmpty()) {
			return true;
		}
		String qMatch = this.searchMatchDiacritics ? q : BrowserSearchHelper.foldDiacriticsLower(q);
		boolean keyIdQuery = BrowserSearchHelper.isKeyIdQuery(q);
		return scoreQueryMatch(key, qMatch, keyIdQuery, LiveTranslatorClient.refManager, LiveTranslatorClient.packManager) > 0;
	}

	@Override
	public void onClose() {
		saveCurrent();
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
	public boolean keyPressed(KeyEvent event) {
		int keyCode = event.key();

		if (event.isEscape()) {
			if (this.namespaceDropdownOpen) {
				this.namespaceDropdownOpen = false;
				return true;
			}
			onClose();
			return true;
		}

		boolean shift = event.hasShiftDown();

		// Ctrl shortcuts
		if (event.hasControlDown() && !event.hasAltDown()) {
			if (keyCode == InputConstants.KEY_Z && this.getFocused() != this.searchBox) {
				if (shift) {
					performRedo();
				} else {
					performUndo();
				}
				return true;
			}
			if (keyCode == InputConstants.KEY_Y && this.getFocused() != this.searchBox) {
				performRedo();
				return true;
			}
			if (keyCode == InputConstants.KEY_M) {
				setMultiLineMode(!this.multiLineMode, true);
				focusActiveEditor();
				return true;
			}
			if (event.isUp() && this.getFocused() != this.searchBox) {
				selectIndex(Math.max(0, selectedIndex - 1));
				return true;
			}
			if (event.isDown() && this.getFocused() != this.searchBox) {
				selectIndex(Math.min(filteredKeys.size() - 1, selectedIndex + 1));
				return true;
			}
		}

		// Enter = Save & Next, Shift+Enter = New line (consistent across both single-line and multi-line)
		if ((keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) && isEditorFocused()) {
			if (shift) {
				if (!this.multiLineMode && this.editBox != null) {
					int cursor = this.editBox.getCursorPosition();
					String cur = this.editBox.getValue();
					int pos = Math.max(0, Math.min(cursor, cur.length()));
					String withNewline = cur.substring(0, pos) + "\n" + cur.substring(pos);
					setMultiLineMode(true, false);
					setInputValue(withNewline);
					this.draftDirtySinceMs = System.currentTimeMillis();
					((MultiLineEditBoxAccessor) multiEditBox).livetranslator$getTextField()
							.seekCursor(Whence.ABSOLUTE, pos + 1);
					focusActiveEditor();
				} else {
					insertAtCursor("\n");
				}
				return true;
			}
			saveAndNext();
			return true;
		}

		if (event.isCycleFocus() && this.currentSuggestion != null && !shift && isEditorFocused()) {
			applySuggestion();
			return true;
		}

		if (!this.multiLineMode || this.getFocused() != this.multiEditBox) {
			if (event.isUp() && this.getFocused() != this.searchBox) {
				selectIndex(Math.max(0, selectedIndex - 1));
				return true;
			}
			if (event.isDown() && this.getFocused() != this.searchBox) {
				selectIndex(Math.min(filteredKeys.size() - 1, selectedIndex + 1));
				return true;
			}
		}

		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();

		if (event.isLeftMouse()) {
			// Handle open namespace dropdown before anything behind it
			if (this.namespaceDropdownOpen) {
				int newNsScroll = this.namespaceScrollbar.mouseClicked(mx, my);
				if (newNsScroll >= 0) {
					this.namespaceDropdownScroll = newNsScroll;
					return true;
				}
				int dropRight = this.namespaceScrollbar.isVisible()
						? (this.namespaceScrollbar.getTrackX() - 2)
						: (this.nsDropX + this.nsDropW - 1);
				if (mx >= this.nsDropX + 1 && mx < dropRight
						&& my >= this.nsDropY + 2 && my < this.nsDropY + this.nsDropH - 2) {
					int rowIdx = this.namespaceDropdownScroll + (int) ((my - (this.nsDropY + 2)) / NS_DROP_ROW_H);
					if (rowIdx >= 0 && rowIdx < this.namespaceOptions.size()) {
						selectNamespace(this.namespaceOptions.get(rowIdx).id());
						return true;
					}
				}
				this.namespaceDropdownOpen = false;
				return true;
			}

			// Namespace selector button at top of left sidebar
			if (mx >= 4 && mx < SIDEBAR_W - 4 && my >= SIDEBAR_NS_TOP && my < SIDEBAR_NS_TOP + SIDEBAR_NS_H) {
				if (this.namespaceOptions.size() > 1) {
					this.namespaceDropdownOpen = true;
					this.namespaceDropdownScroll = 0;
				}
				return true;
			}

			// Auto-save when clicking the search box so edits are never lost
			if (this.searchBox != null
					&& mx >= this.searchBox.getX() && mx < this.searchBox.getX() + this.searchBox.getWidth()
					&& my >= this.searchBox.getY() && my < this.searchBox.getY() + this.searchBox.getHeight()) {
				saveCurrent();
			}

			// Inline Flag & Ignore Same-as-EN pills in editor header
			if (flagPillW > 0 && mx >= flagPillX && mx < flagPillX + flagPillW
					&& my >= flagPillY && my < flagPillY + flagPillH) {
				toggleCurrentFlag();
				return true;
			}
			if (ignorePillW > 0 && mx >= ignorePillX && mx < ignorePillX + ignorePillW
					&& my >= ignorePillY && my < ignorePillY + ignorePillH) {
				toggleCurrentSameAsEnIgnored();
				return true;
			}

			int newCatScroll = this.catScrollbar.mouseClicked(mx, my);
			if (newCatScroll >= 0) {
				this.catScroll = newCatScroll;
				return true;
			}
			int newListScroll = this.listScrollbar.mouseClicked(mx, my);
			if (newListScroll >= 0) {
				this.listScroll = newListScroll;
				return true;
			}
			if (this.referencePanel.mouseClicked(mx, my, copied -> {
				setInputValue(copied);
				this.draftDirtySinceMs = System.currentTimeMillis();
				showNotice(UiText.str("livetranslator.notice.copied_ref", "Copied reference to editor"));
				focusActiveEditor();
			})) {
				return true;
			}

			int catClickRight = this.catScrollbar.isVisible() ? (this.catScrollbar.getTrackX() - 2) : SIDEBAR_W;
			int catBottomY = this.height - SIDEBAR_FOOTER_H - 2;
			if (mx >= 4 && mx < catClickRight && my >= CAT_TOP_Y && my < catBottomY) {
				int relY = (int) (my - CAT_TOP_Y);
				int catIdx = catScroll + relY / CAT_ROW_H;
				if (catIdx >= 0 && catIdx < visibleCategories.size()) {
					saveCurrent();
					activeCategory = visibleCategories.get(catIdx);
					listScroll = 0;
					rebuildFilteredList(currentSelectedKey());
					return true;
				}
			}

			if (this.currentSuggestion != null
					&& mx >= listX + 6 && mx <= listX + listW - 6
					&& my >= suggestY && my <= suggestY + 14) {
				applySuggestion();
				return true;
			}

			if (this.currentSuggestion == null && !this.currentPlaceholders.isEmpty()
					&& this.placeholderBar.handleClick(mx, my, this::insertAtCursor)) {
				focusActiveEditor();
				return true;
			}

			int listClickRight = this.listScrollbar.isVisible() ? (this.listScrollbar.getTrackX() - 2) : (listX + listW);
			if (mx >= listX && mx < listClickRight && my >= listY && my < listY + listH) {
				int relY = (int) (my - listY);
				int rowIdx = listScroll + relY / ROW_H;
				if (rowIdx >= 0 && rowIdx < filteredKeys.size()) {
					selectIndex(rowIdx);
					return true;
				}
			}
		}

		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (event.isLeftMouse()) {
			if (this.namespaceDropdownOpen) {
				int newNsScroll = this.namespaceScrollbar.mouseDragged(event.y());
				if (newNsScroll >= 0) {
					this.namespaceDropdownScroll = newNsScroll;
					return true;
				}
				return true;
			}
			int newCatScroll = this.catScrollbar.mouseDragged(event.y());
			if (newCatScroll >= 0) {
				this.catScroll = newCatScroll;
				return true;
			}
			int newListScroll = this.listScrollbar.mouseDragged(event.y());
			if (newListScroll >= 0) {
				this.listScroll = newListScroll;
				return true;
			}
			if (this.referencePanel.mouseDragged(event.y())) {
				return true;
			}
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		boolean handled = this.namespaceScrollbar.mouseReleased();
		handled |= this.catScrollbar.mouseReleased();
		handled |= this.listScrollbar.mouseReleased();
		handled |= this.referencePanel.mouseReleased();
		if (handled) {
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (this.namespaceDropdownOpen) {
			if (mouseX >= this.nsDropX && mouseX < this.nsDropX + this.nsDropW
					&& mouseY >= this.nsDropY && mouseY < this.nsDropY + this.nsDropH) {
				int visible = Math.max(1, (this.nsDropH - 4) / NS_DROP_ROW_H);
				int maxScroll = Math.max(0, this.namespaceOptions.size() - visible);
				this.namespaceDropdownScroll = Math.max(0, Math.min(this.namespaceDropdownScroll + (verticalAmount > 0 ? -2 : 2), maxScroll));
				return true;
			}
			return true;
		}
		if (this.referencePanel.mouseScrolled(mouseX, mouseY, verticalAmount)) {
			return true;
		}
		int delta = verticalAmount > 0 ? -3 : 3;
		if (mouseX < SIDEBAR_W && mouseY >= CAT_TOP_Y && mouseY < this.height - SIDEBAR_FOOTER_H) {
			int visibleCats = Math.max(1, (this.height - CAT_TOP_Y - SIDEBAR_FOOTER_H - 2) / CAT_ROW_H);
			int maxCatScroll = Math.max(0, this.visibleCategories.size() - visibleCats);
			catScroll = Math.max(0, Math.min(catScroll + (verticalAmount > 0 ? -1 : 1), maxCatScroll));
			return true;
		}
		if (mouseX >= listX && mouseY >= listY && mouseY < listY + listH) {
			int visibleRows = Math.max(1, listH / ROW_H);
			int maxScroll = Math.max(0, filteredKeys.size() - visibleRows);
			listScroll = Math.max(0, Math.min(listScroll + delta, maxScroll));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		graphics.fill(0, 0, this.width, this.height, 0xFF10131A);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		int mx = graphics.mouseX();
		int my = graphics.mouseY();
		// Suppress background hover highlights & tooltips while the floating namespace dropdown is open
		int bgMx = this.namespaceDropdownOpen ? -1 : mx;
		int bgMy = this.namespaceDropdownOpen ? -1 : my;

		// Header bar
		graphics.fill(0, 0, this.width, HEADER_H, 0xFF1B202C);
		graphics.fill(0, HEADER_H, this.width, HEADER_H + 1, 0xFF314056);

		int[] totalStats = categoryStats.getOrDefault(TranslationCategory.ALL, new int[]{0, 0});
		int done = totalStats[0];
		int total = totalStats[1];
		double pct = total > 0 ? (done * 100.0 / total) : 0.0;
		NamespaceOption curNsOpt = currentNamespaceOption();
		String titlePrefix = NS_VANILLA.equals(this.activeNamespace)
				? LiveTranslatorClient.packManager.getDisplayLabel()
				: (LiveTranslatorClient.packManager.getDisplayLabel() + " · " + curNsOpt.shortLabel());
		String progressText = String.format(Locale.ROOT, "%s  %d / %d (%.1f%%)",
				titlePrefix, done, total, pct);
		if (this.scopedFlaggedCount > 0) {
			progressText += "  [" + UiText.str("livetranslator.browser.flagged_count", "%s flagged", this.scopedFlaggedCount) + "]";
		}
		int maxTitleW = Math.max(0, headerButtonsLeftX - 14);
		String shownTitle = maxTitleW >= 24 ? font.plainSubstrByWidth(progressText, maxTitleW) : "";
		if (!shownTitle.isEmpty()) {
			graphics.text(font, shownTitle, 8, 10, 0xFF7CE8B5);
		}

		// Progress bar next to title
		int pbX = 8 + font.width(shownTitle) + 10;
		int pbW = Math.min(110, Math.max(0, (headerButtonsLeftX - 12) - pbX));
		if (pbW >= 30) {
			graphics.fill(pbX, 11, pbX + pbW, 18, 0xFF0E1117);
			int fillW = total > 0 ? (int) Math.round(pbW * (done / (double) total)) : 0;
			if (fillW > 0) {
				graphics.fill(pbX, 11, pbX + fillW, 18, 0xFF4CAF7D);
			}
			graphics.outline(pbX, 11, pbW, 7, 0xFF3E506B);
		}

		// Shortcuts [?] badge next to Filter button
		boolean helpHovered = bgMx >= helpBadgeX && bgMx < helpBadgeX + helpBadgeW
				&& bgMy >= helpBadgeY && bgMy < helpBadgeY + 20;
		graphics.fill(helpBadgeX, helpBadgeY, helpBadgeX + helpBadgeW, helpBadgeY + 20,
				helpHovered ? 0xFF2B4B6B : 0xFF1B2433);
		graphics.outline(helpBadgeX, helpBadgeY, helpBadgeW, 20,
				helpHovered ? 0xFF8FD3FF : 0xFF3E506B);
		graphics.centeredText(font, "?", helpBadgeX + helpBadgeW / 2, helpBadgeY + 6,
				helpHovered ? 0xFFFFFFFF : 0xFF8FD3FF);
		if (helpHovered) {
			List<Component> tips = List.of(
					UiText.text("livetranslator.shortcuts.enter", "Enter: Save & Next").withStyle(ChatFormatting.GRAY),
					UiText.text("livetranslator.shortcuts.shift_enter", "Shift+Enter: New line").withStyle(ChatFormatting.GRAY),
					UiText.text("livetranslator.shortcuts.ctrl_m", "Ctrl+M: Toggle Multi-line").withStyle(ChatFormatting.GRAY),
					UiText.text("livetranslator.shortcuts.undo_redo", "Ctrl+Z / Ctrl+Y: Undo / Redo").withStyle(ChatFormatting.GRAY),
					UiText.text("livetranslator.shortcuts.esc", "ESC: Save & Close").withStyle(ChatFormatting.GRAY)
			);
			graphics.setComponentTooltipForNextFrame(font, tips, mx, my);
		}

		// Sidebar background + Namespace selector + Categories
		graphics.fill(0, HEADER_H + 1, SIDEBAR_W, this.height, 0xFF141822);
		graphics.fill(SIDEBAR_W, HEADER_H + 1, SIDEBAR_W + 1, this.height, 0xFF283244);

		int nsBtnX = 4;
		int nsBtnW = SIDEBAR_W - 8;
		boolean hasMultipleNs = this.namespaceOptions.size() > 1;
		boolean nsBtnHovered = !this.namespaceDropdownOpen
				&& mx >= nsBtnX && mx < nsBtnX + nsBtnW
				&& my >= SIDEBAR_NS_TOP && my < SIDEBAR_NS_TOP + SIDEBAR_NS_H;
		boolean isModScope = !NS_VANILLA.equals(this.activeNamespace);
		int nsBg = this.namespaceDropdownOpen
				? 0xFF21344A
				: (isModScope
				? (nsBtnHovered ? 0xFF21374F : 0xFF1A2B3D)
				: (nsBtnHovered && hasMultipleNs ? 0xFF222A3A : 0xFF1B212E));
		int nsBorder = (this.namespaceDropdownOpen || isModScope)
				? 0xFF56B4E9
				: (nsBtnHovered && hasMultipleNs ? 0xFF6E8AA8 : 0xFF334155);
		graphics.fill(nsBtnX, SIDEBAR_NS_TOP, nsBtnX + nsBtnW, SIDEBAR_NS_TOP + SIDEBAR_NS_H, nsBg);
		graphics.outline(nsBtnX, SIDEBAR_NS_TOP, nsBtnW, SIDEBAR_NS_H, nsBorder);
		String chevron = hasMultipleNs ? (this.namespaceDropdownOpen ? "▴" : "▾") : "";
		int chevW = chevron.isEmpty() ? 0 : (font.width(chevron) + 6);
		String nsLabelText = font.plainSubstrByWidth(curNsOpt.shortLabel(), Math.max(24, nsBtnW - chevW - 10));
		graphics.text(font, nsLabelText, nsBtnX + 6, SIDEBAR_NS_TOP + 6, isModScope ? 0xFF8FD3FF : 0xFFE6ECF5);
		if (!chevron.isEmpty()) {
			graphics.text(font, chevron, nsBtnX + nsBtnW - font.width(chevron) - 5, SIDEBAR_NS_TOP + 6,
					isModScope ? 0xFF8FD3FF : 0xFF9AA6B8);
		}
		if (nsBtnHovered) {
			List<Component> nsTip = new ArrayList<>();
			nsTip.add(UiText.text("livetranslator.namespace.tooltip_title", "Namespace: %s", curNsOpt.label())
					.withStyle(ChatFormatting.AQUA));
			int modCount = Math.max(0, this.namespaceOptions.size() - 3);
			if (hasMultipleNs) {
				String modsLabel = modCount == 1
						? UiText.str("livetranslator.export.mod_one", "1 mod")
						: UiText.str("livetranslator.export.mod_many", "%s mods", modCount);
				nsTip.add(UiText.text("livetranslator.namespace.tooltip_switch",
						"Click to switch between Vanilla and %s", modsLabel).withStyle(ChatFormatting.GRAY));
			} else {
				nsTip.add(UiText.text("livetranslator.namespace.tooltip_none",
						"No additional mod lang files detected").withStyle(ChatFormatting.GRAY));
			}
			graphics.setComponentTooltipForNextFrame(font, nsTip, mx, my);
		}

		graphics.fill(4, SIDEBAR_NS_TOP + SIDEBAR_NS_H + 4, SIDEBAR_W - 4, SIDEBAR_NS_TOP + SIDEBAR_NS_H + 5, 0xFF283244);

		List<TranslationCategory> cats = this.visibleCategories;
		int cy = CAT_TOP_Y;
		int catBottomY = this.height - SIDEBAR_FOOTER_H - 2;
		int catAreaH = Math.max(16, catBottomY - CAT_TOP_Y);
		int visibleCats = Math.max(1, catAreaH / CAT_ROW_H);
		this.catScrollbar.update(SIDEBAR_W - ScrollbarHelper.DEFAULT_WIDTH - 1, CAT_TOP_Y,
				ScrollbarHelper.DEFAULT_WIDTH, Math.max(16, catBottomY - CAT_TOP_Y),
				cats.size(), visibleCats, catScroll);
		int catRight = this.catScrollbar.isVisible() ? (SIDEBAR_W - ScrollbarHelper.DEFAULT_WIDTH - 3) : (SIDEBAR_W - 3);

		graphics.enableScissor(0, CAT_TOP_Y, SIDEBAR_W, catBottomY);
		for (int i = catScroll; i < cats.size() && i < catScroll + visibleCats + 1; i++) {
			TranslationCategory cat = cats.get(i);
			boolean active = (cat == activeCategory);
			if (active) {
				graphics.fill(3, cy, catRight, cy + CAT_ROW_H - 1, 0xFF264038);
				graphics.fill(3, cy, 5, cy + CAT_ROW_H - 1, 0xFF7CE8B5);
			}
			int[] st = categoryStats.getOrDefault(cat, new int[]{0, 0});
			String countStr = st[0] + "/" + st[1];
			int countW = font.width(countStr);
			String catLabel = UiText.str(cat.translationKey(), cat.displayName());
			String nameStr = font.plainSubstrByWidth(catLabel, Math.max(24, catRight - countW - 11));
			graphics.text(font, nameStr, 8, cy + 4, active ? 0xFFFFFFFF : 0xFFC0CAD8);
			graphics.text(font, countStr, catRight - countW - 3, cy + 4, st[0] > 0 ? 0xFF7CE8B5 : 0xFF6B7280);
			cy += CAT_ROW_H;
		}
		graphics.disableScissor();
		this.catScrollbar.render(graphics, bgMx, bgMy);

		// Divider above sidebar footer tool buttons
		graphics.fill(4, catBottomY, SIDEBAR_W - 4, catBottomY + 1, 0xFF283244);

		// Key list frame
		graphics.fill(listX, listY, listX + listW, listY + listH, 0xFF141822);
		graphics.outline(listX, listY, listW, listH, 0xFF283244);

		int visibleRows = Math.max(1, listH / ROW_H);
		this.listScrollbar.update(listX + listW - ScrollbarHelper.DEFAULT_WIDTH - 1, listY + 1,
				ScrollbarHelper.DEFAULT_WIDTH, listH - 2,
				filteredKeys.size(), visibleRows, listScroll);
		int rowRightX = this.listScrollbar.isVisible()
				? (listX + listW - ScrollbarHelper.DEFAULT_WIDTH - 3)
				: (listX + listW - 1);
		int effectiveListW = rowRightX - listX;

		TranslationPackManager pack = LiveTranslatorClient.packManager;
		ReferenceLanguageManager refs = LiveTranslatorClient.refManager;
		List<ReferenceLanguageManager.RefLang> activeRefs = refs.getActiveLanguages();
		String primaryRefCode = activeRefs.isEmpty() ? "en_us" : activeRefs.getFirst().code();

		TranslationQaChecker.Issue hoveredRowIssue = null;
		graphics.enableScissor(listX + 1, listY + 1, rowRightX, listY + listH - 1);
		if (filteredKeys.isEmpty()) {
			String emptyLabel = (statusFilter == StatusFilter.ISSUES)
					? UiText.str("livetranslator.browser.no_issues", "No QA issues found")
					: UiText.str("livetranslator.browser.no_matches", "No matching keys");
			graphics.centeredText(font, emptyLabel, listX + listW / 2, listY + listH / 2 - 4, 0xFF6B7280);
		} else {
			for (int i = 0; i < visibleRows + 1; i++) {
				int idx = listScroll + i;
				if (idx >= filteredKeys.size()) {
					break;
				}
				String key = filteredKeys.get(idx);
				int ry = listY + i * ROW_H;
				boolean selected = (idx == selectedIndex);
				boolean hasTrans = pack.has(key);
				boolean isFlagged = pack.isFlagged(key);
				TranslationQaChecker.Issue rowIssue = (hasTrans && (statusFilter == StatusFilter.ISSUES || selected))
						? getQaIssue(key)
						: null;

				if (selected) {
					graphics.fill(listX + 1, ry, rowRightX, ry + ROW_H, isFlagged ? 0xFF3A311E : 0xFF233B34);
				} else if (i % 2 == 1) {
					graphics.fill(listX + 1, ry, rowRightX, ry + ROW_H, 0xFF171C27);
				}

				int dotColor;
				if (statusFilter == StatusFilter.ISSUES && rowIssue != null) {
					dotColor = rowIssue.type().fgColor();
				} else if (isFlagged) {
					dotColor = 0xFFFFB74D;
				} else {
					dotColor = hasTrans ? 0xFF56D693 : 0xFF475569;
				}
				graphics.fill(listX + 6, ry + 6, listX + 11, ry + 11, dotColor);

				int rightLimitX = rowRightX - 6;
				if (statusFilter == StatusFilter.ISSUES && rowIssue != null) {
					String tag = rowIssue.shortTag();
					int tagW = font.width(tag) + 8;
					int tagX = rightLimitX - tagW;
					int tagY = ry + 3;
					int tagH = 12;
					graphics.fill(tagX, tagY, tagX + tagW, tagY + tagH, rowIssue.type().bgColor());
					graphics.outline(tagX, tagY, tagW, tagH, rowIssue.type().fgColor());
					graphics.text(font, tag, tagX + 4, tagY + 2, rowIssue.type().fgColor());
					if (bgMx >= tagX && bgMx < tagX + tagW && bgMy >= Math.max(listY + 1, tagY)
							&& bgMy < Math.min(listY + listH - 1, tagY + tagH)) {
						hoveredRowIssue = rowIssue;
					}
					rightLimitX = tagX - 6;
				}

				String fallbackRef = refs.getRaw(primaryRefCode, key);
				if (fallbackRef.isEmpty()) {
					fallbackRef = refs.getRaw("en_us", key);
				}
				String targetVal = pack.get(key);
				boolean isCustomUntranslated = (targetVal == null || targetVal.isEmpty()) && fallbackRef.isEmpty();
				String primaryText = (targetVal != null && !targetVal.isEmpty())
						? targetVal
						: (fallbackRef.isEmpty()
								? UiText.str("livetranslator.browser.custom_key", "(custom key)")
								: fallbackRef);
				if (primaryText.indexOf('\n') >= 0) {
					primaryText = primaryText.replace("\n", " ↵ ");
				}
				int availRowW = Math.max(40, rightLimitX - (listX + 16));
				int halfW = Math.max(40, availRowW / 2);
				String leftShown = font.plainSubstrByWidth(primaryText, halfW);
				int leftColor = hasTrans ? 0xFFE8FFF3 : (isCustomUntranslated ? 0xFF7D8A9C : 0xFFD1D9E6);
				graphics.text(font, leftShown, listX + 16, ry + 5, leftColor);

				String rightKeyDisplay = key;
				if (NS_ALL_MODS.equals(this.activeNamespace) || NS_ALL.equals(this.activeNamespace)) {
					String rowNs = this.keyIndex != null ? this.keyIndex.namespaceOf(key) : refs.getNamespace(key);
					if (rowNs != null && !NS_VANILLA.equals(rowNs)) {
						rightKeyDisplay = "[" + rowNs + "] " + key;
					}
				}
				String rightShown = font.plainSubstrByWidth(rightKeyDisplay, Math.max(30, availRowW - halfW - 8));
				int rightW = font.width(rightShown);
				graphics.text(font, rightShown, rightLimitX - rightW, ry + 5, 0xFF6E7B8F);
			}
		}
		graphics.disableScissor();
		this.listScrollbar.render(graphics, bgMx, bgMy);
		if (hoveredRowIssue != null) {
			List<Component> issueTip = List.of(
					Component.literal(hoveredRowIssue.shortTag()).withStyle(ChatFormatting.GOLD),
					Component.literal(hoveredRowIssue.detail()).withStyle(ChatFormatting.GRAY)
			);
			graphics.setComponentTooltipForNextFrame(font, issueTip, mx, my);
		}

		// Bottom editor panel
		String selKey = currentSelectedKey();
		boolean selFlagged = selKey != null && pack.isFlagged(selKey);
		graphics.fill(listX, editorY, listX + listW, editorY + editorH, 0xFF171C27);
		graphics.outline(listX, editorY, listW, editorH, selFlagged ? 0xFFFFB74D : 0xFF3E6B5B);

		this.flagPillW = 0;
		this.ignorePillW = 0;
		if (selKey == null) {
			graphics.centeredText(font, UiText.str("livetranslator.browser.select_key", "Select a key to edit"),
					listX + listW / 2, editorY + 20, 0xFF6B7280);
		} else {
			int headerY = editorY + 6;
			int rightCursor = listX + listW - 8;

			// Key count on far right
			String countTag = (selectedIndex + 1) + " / " + filteredKeys.size();
			int countW = font.width(countTag);
			graphics.text(font, countTag, rightCursor - countW, headerY, 0xFF7D8A9C);
			rightCursor -= countW + 8;

			// "Likely to clip" indicator pill (only shown on overflow)
			int widthBadgeW = WidthBadge.renderRightAligned(graphics, font, rightCursor, headerY,
					Math.max(0, rightCursor - (listX + 150)), bgMx, bgMy, this.cachedWidthResult);
			if (widthBadgeW > 0) {
				rightCursor -= widthBadgeW + 6;
			}

			// Inline Flag pill between key text and right-hand indicators
			String flagText = "⚑ " + (selFlagged
					? UiText.str("livetranslator.flag.flagged", "Flagged")
					: UiText.str("livetranslator.flag.flag", "Flag"));
			int fpW = font.width(flagText) + 8;
			int fpH = 12;
			int fpX = rightCursor - fpW;
			int fpY = headerY - 2;
			if (fpX > listX + 90) {
				this.flagPillX = fpX;
				this.flagPillY = fpY;
				this.flagPillW = fpW;
				this.flagPillH = fpH;
				boolean flagHovered = bgMx >= fpX && bgMx < fpX + fpW && bgMy >= fpY && bgMy < fpY + fpH;
				int fBg = selFlagged
						? (flagHovered ? 0xFF4A3A1E : 0xFF3A2E18)
						: (flagHovered ? 0xFF283446 : 0xFF1D2432);
				int fBorder = selFlagged ? 0xFFFFB74D : (flagHovered ? 0xFF6E8AA8 : 0xFF3A4961);
				int fFg = selFlagged ? 0xFFFFD54F : (flagHovered ? 0xFFE6ECF5 : 0xFFAAB6C8);
				graphics.fill(fpX, fpY, fpX + fpW, fpY + fpH, fBg);
				graphics.outline(fpX, fpY, fpW, fpH, fBorder);
				graphics.text(font, flagText, fpX + 4, fpY + 2, fFg);
				rightCursor = fpX - 6;
			}

			// Inline "Ignore EN" / "Ignored EN" pill when entry matches English (lets translators dismiss intentional loanwords)
			boolean selIgnoredEn = pack.isSameAsEnIgnored(selKey);
			boolean showIgnorePill = this.cachedIdenticalToEnglish || selIgnoredEn;
			if (showIgnorePill) {
				String ignText = selIgnoredEn
						? ("✓ " + UiText.str("livetranslator.qa.ignored_en", "Ignored EN"))
						: UiText.str("livetranslator.qa.ignore_en", "Ignore EN");
				int ipW = font.width(ignText) + 8;
				int ipH = 12;
				int ipX = rightCursor - ipW;
				int ipY = headerY - 2;
				if (ipX > listX + 100) {
					this.ignorePillX = ipX;
					this.ignorePillY = ipY;
					this.ignorePillW = ipW;
					this.ignorePillH = ipH;
					boolean ignHovered = bgMx >= ipX && bgMx < ipX + ipW && bgMy >= ipY && bgMy < ipY + ipH;
					int iBg = selIgnoredEn
							? (ignHovered ? 0xFF25473A : 0xFF1A332A)
							: (ignHovered ? 0xFF273B52 : 0xFF1A283A);
					int iBorder = selIgnoredEn ? 0xFF56D693 : (ignHovered ? 0xFF8FD3FF : 0xFF46698A);
					int iFg = selIgnoredEn ? 0xFF7CE8B5 : (ignHovered ? 0xFFFFFFFF : 0xFF8FD3FF);
					graphics.fill(ipX, ipY, ipX + ipW, ipY + ipH, iBg);
					graphics.outline(ipX, ipY, ipW, ipH, iBorder);
					graphics.text(font, ignText, ipX + 4, ipY + 2, iFg);
					if (ignHovered) {
						Component tip = (selIgnoredEn
								? UiText.text("livetranslator.qa.unignore_en_tip",
										"Click to re-enable 'Same as EN' QA warning for this key")
								: UiText.text("livetranslator.qa.ignore_en_tip",
										"Click to mark identical-to-English text as intentional for this key"))
								.withStyle(ChatFormatting.GRAY);
						graphics.setComponentTooltipForNextFrame(font, List.of(tip), mx, my);
					}
					rightCursor = ipX - 6;
				}
			}

			// Live QA / Placeholder warning if present (Width overflow is already shown by WidthBadge above)
			String warn = this.cachedPlaceholderWarning;
			int warnColor = 0xFFFFB74D;
			if (warn == null && this.cachedLiveQaIssue != null
					&& this.cachedLiveQaIssue.type() != TranslationQaChecker.IssueType.WIDTH) {
				warn = this.cachedLiveQaIssue.detail();
				warnColor = this.cachedLiveQaIssue.type().fgColor();
			}
			if (warn != null && rightCursor > listX + 140) {
				String wt = font.plainSubstrByWidth("⚠ " + warn, Math.max(40, rightCursor - (listX + 120)));
				int ww = font.width(wt);
				graphics.text(font, wt, rightCursor - ww, headerY, warnColor);
				rightCursor -= ww + 8;
			}

			// Key name (+ mod namespace pill if non-vanilla) + unsaved / status notice on left
			int leftX = listX + 8;
			String selNs = this.keyIndex != null ? this.keyIndex.namespaceOf(selKey) : refs.resolveNamespace(selKey);
			if (selNs != null && !NS_VANILLA.equals(selNs)) {
				String nsPill = "[" + selNs + "]";
				int npW = font.width(nsPill) + 6;
				if (leftX + npW + 60 < rightCursor) {
					graphics.fill(leftX, headerY - 2, leftX + npW, headerY + 10, 0xFF1A2D42);
					graphics.outline(leftX, headerY - 2, npW, 12, 0xFF56B4E9);
					graphics.text(font, nsPill, leftX + 3, headerY, 0xFF8FD3FF);
					leftX += npW + 6;
				}
			}
			int availLeft = Math.max(60, rightCursor - leftX);
			boolean unsaved = hasUnsavedDraft();
			boolean showNoticeNow = statusNotice != null && System.currentTimeMillis() < statusNoticeUntilMs;
			String trailingTag = unsaved
					? ("  • " + UiText.str("livetranslator.editor.unsaved", "unsaved"))
					: (showNoticeNow ? ("  · " + statusNotice) : "");
			int tagW = trailingTag.isEmpty() ? 0 : Math.min(font.width(trailingTag), Math.max(0, availLeft / 2));
			String keyHeader = font.plainSubstrByWidth(selKey, Math.max(40, availLeft - tagW));
			graphics.text(font, keyHeader, leftX, headerY, selFlagged ? 0xFFFFD54F : 0xFF7CE8B5);
			if (!trailingTag.isEmpty() && availLeft - font.width(keyHeader) > 24) {
				String shownTag = font.plainSubstrByWidth(trailingTag, availLeft - font.width(keyHeader));
				graphics.text(font, shownTag, leftX + font.width(keyHeader), headerY,
						unsaved ? 0xFFFFD54F : 0xFF8FD3FF);
			}

			// Wrapped & scrollable reference languages panel
			int refTop = editorY + 19;
			boolean hasHelperBar = (currentSuggestion != null) || !currentPlaceholders.isEmpty();
			int refBottom = hasHelperBar ? (suggestY - 3) : (inputY - 4);
			this.referencePanel.render(graphics, font, listX + 6, refTop, listW - 12, Math.max(0, refBottom - refTop),
					bgMx, bgMy, this.width, selKey, refs);

			if (currentSuggestion != null) {
				this.placeholderBar.clear();
				int sx = listX + 6;
				int sw = listW - 12;
				graphics.fill(sx, suggestY, sx + sw, suggestY + 14, currentSuggestion.exactMatch() ? 0xFF19352A : 0xFF182A2E);
				graphics.outline(sx, suggestY, sw, 14, currentSuggestion.exactMatch() ? 0xFF56D693 : 0xFF3E7A75);
				String badge = UiText.str("livetranslator.glossary.suggest_badge", "Tab · %s: ", currentSuggestion.badge());
				graphics.text(font, badge, sx + 5, suggestY + 3, currentSuggestion.exactMatch() ? 0xFF7CE8B5 : 0xFF80CBC4);
				String cand = font.plainSubstrByWidth(currentSuggestion.text(), sw - font.width(badge) - 10);
				graphics.text(font, cand, sx + 5 + font.width(badge), suggestY + 3, 0xFFE8FFF3);
			} else if (!currentPlaceholders.isEmpty()) {
				this.placeholderBar.render(graphics, font, listX + 6, suggestY, listW - 12, bgMx, bgMy, currentPlaceholders);
			} else {
				this.placeholderBar.clear();
			}

			// Sleek dark themed frame behind MultiLineEditBox when active
			if (this.multiLineMode && this.multiEditBox != null && this.multiEditBox.isVisible()) {
				int bx = this.multiEditBox.getX();
				int by = this.multiEditBox.getY();
				int bw = this.multiEditBox.getWidth();
				int bh = this.multiEditBox.getHeight();
				boolean focused = this.multiEditBox.isFocused();
				graphics.fill(bx, by, bx + bw, by + bh, 0xFF0E121A);
				graphics.outline(bx, by, bw, bh, focused ? 0xFF7CE8B5 : 0xFF36455E);
			}
		}

		super.extractRenderState(graphics);

		if (!this.namespaceDropdownOpen && this.searchAccentsBtn != null && this.searchAccentsBtn.isHovered()) {
			List<Component> tip = List.of(
					(this.searchMatchDiacritics
							? UiText.text("livetranslator.accents.tip_on_title", "Match Accents: ON")
							: UiText.text("livetranslator.accents.tip_off_title", "Match Accents: OFF"))
							.withStyle(ChatFormatting.AQUA),
					(this.searchMatchDiacritics
							? UiText.text("livetranslator.accents.tip_on_desc",
									"Exact diacritics required (e ≠ ê, s ≠ ş, i ≠ ı)")
							: UiText.text("livetranslator.accents.tip_off_desc",
									"Ignores accents/diacritics (e matches ê/é, s matches ş, i matches ı)"))
							.withStyle(ChatFormatting.GRAY)
			);
			graphics.setComponentTooltipForNextFrame(font, tip, mx, my);
		}

		// Floating Namespace / Mod dropdown menu (rendered last so it overlays widgets cleanly)
		if (this.namespaceDropdownOpen && !this.namespaceOptions.isEmpty()) {
			renderNamespaceDropdown(graphics, mx, my);
		}
	}

	private void renderNamespaceDropdown(GuiGraphicsExtractor graphics, int mx, int my) {
		int maxVisible = Math.max(1, Math.min(this.namespaceOptions.size(),
				Math.max(4, (this.height - (SIDEBAR_NS_TOP + SIDEBAR_NS_H + 14)) / NS_DROP_ROW_H)));
		this.nsDropX = 4;
		this.nsDropY = SIDEBAR_NS_TOP + SIDEBAR_NS_H + 2;
		this.nsDropW = Math.min(Math.max(SIDEBAR_W + 76, 210), this.width - 12);
		this.nsDropH = maxVisible * NS_DROP_ROW_H + 4;

		int maxScroll = Math.max(0, this.namespaceOptions.size() - maxVisible);
		this.namespaceDropdownScroll = Math.max(0, Math.min(this.namespaceDropdownScroll, maxScroll));

		// Drop shadow + card background
		graphics.fill(nsDropX + 2, nsDropY + 2, nsDropX + nsDropW + 2, nsDropY + nsDropH + 2, 0x99000000);
		graphics.fill(nsDropX, nsDropY, nsDropX + nsDropW, nsDropY + nsDropH, 0xF8131823);
		graphics.outline(nsDropX, nsDropY, nsDropW, nsDropH, 0xFF56B4E9);

		this.namespaceScrollbar.update(nsDropX + nsDropW - ScrollbarHelper.DEFAULT_WIDTH - 1, nsDropY + 2,
				ScrollbarHelper.DEFAULT_WIDTH, nsDropH - 4,
				this.namespaceOptions.size(), maxVisible, this.namespaceDropdownScroll);
		int rowRight = this.namespaceScrollbar.isVisible()
				? (nsDropX + nsDropW - ScrollbarHelper.DEFAULT_WIDTH - 3)
				: (nsDropX + nsDropW - 1);

		NamespaceOption hoveredOpt = null;
		graphics.enableScissor(nsDropX + 1, nsDropY + 2, rowRight, nsDropY + nsDropH - 2);
		for (int i = 0; i < maxVisible + 1; i++) {
			int idx = this.namespaceDropdownScroll + i;
			if (idx >= this.namespaceOptions.size()) {
				break;
			}
			NamespaceOption opt = this.namespaceOptions.get(idx);
			int ry = nsDropY + 2 + i * NS_DROP_ROW_H;
			boolean selected = opt.id().equals(this.activeNamespace);
			boolean hovered = mx >= nsDropX + 1 && mx < rowRight
					&& my >= Math.max(nsDropY + 2, ry)
					&& my < Math.min(nsDropY + nsDropH - 2, ry + NS_DROP_ROW_H);
			if (hovered) {
				hoveredOpt = opt;
			}

			if (selected) {
				graphics.fill(nsDropX + 1, ry, rowRight, ry + NS_DROP_ROW_H, 0xFF1F3834);
				graphics.fill(nsDropX + 1, ry, nsDropX + 3, ry + NS_DROP_ROW_H, 0xFF7CE8B5);
			} else if (hovered) {
				graphics.fill(nsDropX + 1, ry, rowRight, ry + NS_DROP_ROW_H, 0xFF223045);
			}

			// Subtle divider between built-in presets (Vanilla / All Mods / All) and specific mod namespaces
			if (idx > 0 && !opt.preset() && this.namespaceOptions.get(idx - 1).preset()) {
				graphics.fill(nsDropX + 4, ry, rowRight - 4, ry + 1, 0xFF2E3E56);
			}

			int doneCount = this.namespaceDoneCounts.getOrDefault(opt.id(), 0);
			String countStr = doneCount + "/" + opt.totalKeys();
			int countW = font.width(countStr);
			String nameShown = font.plainSubstrByWidth(opt.label(), Math.max(30, (rowRight - nsDropX) - countW - 14));
			int nameColor = selected ? 0xFF7CE8B5 : (opt.preset() ? 0xFFE6ECF5 : 0xFFBFD7F5);
			graphics.text(font, nameShown, nsDropX + 7, ry + 5, nameColor);
			graphics.text(font, countStr, rowRight - countW - 5, ry + 5,
					doneCount > 0 ? 0xFF7CE8B5 : 0xFF6B7280);
		}
		graphics.disableScissor();
		this.namespaceScrollbar.render(graphics, mx, my);

		if (hoveredOpt != null && !hoveredOpt.preset()) {
			String langCode = LiveTranslatorClient.packManager.getLanguageCode();
			List<Component> tip = List.of(
					Component.literal(hoveredOpt.label()).withStyle(ChatFormatting.AQUA),
					Component.literal("assets/" + hoveredOpt.id() + "/lang/" + langCode + ".json")
							.withStyle(ChatFormatting.GRAY)
			);
			graphics.setComponentTooltipForNextFrame(font, tip, mx, my);
		}
	}
}
