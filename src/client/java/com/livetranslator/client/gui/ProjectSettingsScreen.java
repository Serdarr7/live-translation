package com.livetranslator.client.gui;

import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.config.TranslatorConfig;
import com.livetranslator.client.lang.ReferenceLanguageManager;
import com.livetranslator.client.lang.TranslationPackManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Project & reference language configuration screen.
 * Allows creating a new translation pack, loading an existing pack from resourcepacks/,
 * and choosing any combination of built-in Minecraft or custom reference languages.
 */
public class ProjectSettingsScreen extends Screen {
	private static final int HEADER_H = 28;
	private static final int FOOTER_H = 32;
	private static final int ROW_H = 16;

	private final Screen parent;
	private final boolean openBrowserOnSave;
	private final List<String> openPopupKeysOnSave;

	private EditBox packFolderBox;
	private EditBox langCodeBox;
	private EditBox langNameBox;
	private EditBox langRegionBox;
	private Button bidiBtn;
	private Button exportBtn;
	private Button saveBtn;
	private EditBox refSearchBox;
	private boolean firstTimeSetup;

	private boolean bidirectional;
	private final List<String> selectedRefs = new ArrayList<>();
	private final Map<String, List<String>> draftRefsByProject = new HashMap<>();
	private final Map<String, Boolean> draftBidiByProject = new HashMap<>();
	private List<TranslationPackManager.DiscoveredPack> discoveredPacks = List.of();
	private List<ReferenceLanguageManager.AvailableLang> availableLangs = List.of();
	private boolean initialScanDone = false;
	private final Map<String, String> displayNameByCode = new HashMap<>();
	private final List<ReferenceLanguageManager.AvailableLang> filteredAvailable = new ArrayList<>();

	private String lastRefSearch = "";
	private int packScroll = 0;
	private int activeRefScroll = 0;
	private int availRefScroll = 0;

	private final ScrollbarHelper packScrollbar = new ScrollbarHelper();
	private final ScrollbarHelper activeRefScrollbar = new ScrollbarHelper();
	private final ScrollbarHelper availRefScrollbar = new ScrollbarHelper();

	// Layout regions
	private int leftX;
	private int leftW;
	private int rightX;
	private int rightW;
	private int packsBoxY;
	private int packsBoxH;
	private int activeRefsY;
	private int activeRefsH;
	private int availRefsY;
	private int availRefsH;

	public ProjectSettingsScreen(Screen parent, boolean openBrowserOnSave) {
		this(parent, openBrowserOnSave, null);
	}

	public ProjectSettingsScreen(Screen parent, List<String> openPopupKeysOnSave) {
		this(parent, false, openPopupKeysOnSave);
	}

	private ProjectSettingsScreen(Screen parent, boolean openBrowserOnSave, List<String> openPopupKeysOnSave) {
		super(UiText.text("livetranslator.settings.title", "Live Translator Settings"));
		this.parent = parent;
		this.openBrowserOnSave = openBrowserOnSave;
		this.openPopupKeysOnSave = (openPopupKeysOnSave != null && !openPopupKeysOnSave.isEmpty())
				? List.copyOf(openPopupKeysOnSave)
				: null;

		TranslatorConfig cfg = LiveTranslatorClient.config;
		this.bidirectional = cfg.isBidirectional();
		this.selectedRefs.addAll(cfg.getReferenceLanguages());
	}

	private void setAvailableLangs(List<ReferenceLanguageManager.AvailableLang> langs) {
		this.availableLangs = langs != null ? langs : List.of();
		this.displayNameByCode.clear();
		for (ReferenceLanguageManager.AvailableLang lang : this.availableLangs) {
			this.displayNameByCode.put(lang.code(), lang.displayName());
		}
	}

	@Override
	protected void init() {
		TranslatorConfig cfg = LiveTranslatorClient.config;
		this.firstTimeSetup = !cfg.isConfigured();
		Path gameDir = this.minecraft.gameDirectory.toPath();
		if (!this.initialScanDone) {
			this.discoveredPacks = TranslationPackManager.discoverExistingPacks(gameDir);

			String currentFolderInput = packFolderBox != null ? packFolderBox.getValue() : (firstTimeSetup ? "" : cfg.getPackFolder());
			Path currentPackRoot = currentFolderInput.isBlank()
					? null
					: gameDir.resolve("resourcepacks").resolve(TranslatorConfig.sanitizeFolderName(currentFolderInput));
			setAvailableLangs(ReferenceLanguageManager.discoverAvailableLanguages(this.minecraft, currentPackRoot));
			this.initialScanDone = true;
		}

		if (this.selectedRefs.isEmpty()) {
			String gameLang = this.minecraft.getLanguageManager() != null
					? this.minecraft.getLanguageManager().getSelected()
					: "en_us";
			String clean = TranslatorConfig.sanitizeLangCodeOrNull(gameLang);
			this.selectedRefs.add(clean != null ? clean : "en_us");
		}

		int margin = 10;
		int gap = 12;
		this.leftX = margin;
		this.leftW = Math.min(230, Math.max(150, (this.width - margin * 2 - gap) * 46 / 100));
		this.rightX = this.leftX + this.leftW + gap;
		this.rightW = Math.max(120, this.width - this.rightX - margin);

		int contentTop = HEADER_H + 6;
		int contentBottom = this.height - FOOTER_H - 4;
		int availH = Math.max(150, contentBottom - contentTop);

		// Compute responsive left-column spacing so fields + RTL button never collide with the footer
		boolean hasPacks = !discoveredPacks.isEmpty();
		int fieldBoxH = availH < 205 ? 16 : 18;
		int fieldStep = availH < 205 ? 27 : (availH < 245 ? 30 : 35);
		int bidiH = availH < 205 ? 18 : 20;
		int formFixedH = 4 * fieldStep + bidiH + 4;

		int curY = contentTop + 11;
		if (hasPacks) {
			this.packsBoxY = curY;
			int maxPacksH = Math.max(ROW_H + 2, availH - formFixedH - 22);
			this.packsBoxH = Math.min(Math.min(50, discoveredPacks.size() * ROW_H + 2), maxPacksH);
			curY += this.packsBoxH + (availH < 215 ? 10 : 14);
		} else {
			this.packsBoxY = curY;
			this.packsBoxH = 0;
		}

		String prevFolder = packFolderBox != null ? packFolderBox.getValue() : (firstTimeSetup ? "" : cfg.getPackFolder());
		String prevCode = langCodeBox != null ? langCodeBox.getValue() : (firstTimeSetup ? "" : cfg.getLanguageCode());
		String prevName = langNameBox != null ? langNameBox.getValue() : (firstTimeSetup ? "" : cfg.getLanguageName());
		String prevRegion = langRegionBox != null ? langRegionBox.getValue() : (firstTimeSetup ? "" : cfg.getLanguageRegion());

		int labelGap = availH < 205 ? 9 : 11;
		this.packFolderBox = new EditBox(this.font, leftX, curY + labelGap, leftW, fieldBoxH,
				UiText.text("livetranslator.settings.pack_folder", "Pack Folder"));
		this.packFolderBox.setMaxLength(64);
		this.packFolderBox.setValue(prevFolder);
		this.packFolderBox.setResponder(s -> updateSaveButtonState());
		this.addRenderableWidget(this.packFolderBox);
		curY += fieldStep;

		this.langCodeBox = new EditBox(this.font, leftX, curY + labelGap, leftW, fieldBoxH,
				UiText.text("livetranslator.settings.lang_code", "Language Code"));
		this.langCodeBox.setMaxLength(32);
		this.langCodeBox.setValue(prevCode);
		this.langCodeBox.setHint(UiText.text("livetranslator.settings.lang_code_hint", "e.g. eo, cy_gb, fr_ca"));
		this.langCodeBox.setResponder(s -> updateSaveButtonState());
		this.addRenderableWidget(this.langCodeBox);
		curY += fieldStep;

		this.langNameBox = new EditBox(this.font, leftX, curY + labelGap, leftW, fieldBoxH,
				UiText.text("livetranslator.settings.display_name", "Display Name"));
		this.langNameBox.setMaxLength(64);
		this.langNameBox.setValue(prevName);
		this.langNameBox.setHint(UiText.text("livetranslator.settings.display_name_hint", "e.g. Esperanto"));
		this.langNameBox.setResponder(s -> updateSaveButtonState());
		this.addRenderableWidget(this.langNameBox);
		curY += fieldStep;

		this.langRegionBox = new EditBox(this.font, leftX, curY + labelGap, leftW, fieldBoxH,
				UiText.text("livetranslator.settings.region", "Region"));
		this.langRegionBox.setMaxLength(64);
		this.langRegionBox.setValue(prevRegion);
		this.langRegionBox.setHint(UiText.text("livetranslator.settings.region_hint", "e.g. US, UK, Canada, Worldwide"));
		this.addRenderableWidget(this.langRegionBox);
		curY += fieldStep + 1;

		int bidiY = Math.min(curY, contentBottom - bidiH);
		this.bidiBtn = Button.builder(bidiLabel(), btn -> {
			this.bidirectional = !this.bidirectional;
			btn.setMessage(bidiLabel());
		}).bounds(leftX, bidiY, leftW, bidiH).build();
		this.addRenderableWidget(this.bidiBtn);

		// Right column: active reference languages + searchable picker
		this.activeRefsY = contentTop + 11;
		this.activeRefsH = Math.min(82, Math.max(36, availH / 3));

		int searchY = this.activeRefsY + this.activeRefsH + 14;
		String prevSearch = refSearchBox != null ? refSearchBox.getValue() : lastRefSearch;
		this.refSearchBox = new EditBox(this.font, rightX, searchY, rightW, 18,
				UiText.text("livetranslator.settings.search_langs", "Search languages"));
		this.refSearchBox.setMaxLength(64);
		this.refSearchBox.setValue(prevSearch);
		this.refSearchBox.setHint(UiText.text("livetranslator.settings.search_langs_hint", "Search languages..."));
		this.refSearchBox.setResponder(s -> {
			if (!s.equals(this.lastRefSearch)) {
				this.lastRefSearch = s;
				this.availRefScroll = 0;
				rebuildFilteredAvailable();
			}
		});
		this.addRenderableWidget(this.refSearchBox);

		this.availRefsY = searchY + 21;
		this.availRefsH = Math.max(32, contentBottom - this.availRefsY);

		// Footer buttons laid out right-to-left so narrow screens never clip or overlap
		int btnY = this.height - FOOTER_H + 6;
		boolean compactFooter = this.width < 380;
		int btnGap = compactFooter ? 4 : 6;
		int cancelW = compactFooter ? 52 : 66;
		int applyW = compactFooter ? 56 : 72;
		int openW = compactFooter ? 68 : 78;
		int exportW = compactFooter ? 46 : 52;
		int rx = this.width - 8;

		rx -= cancelW;
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.cancel", "Cancel"), btn -> onClose())
				.bounds(rx, btnY, cancelW, 20).build());

		rx -= (applyW + btnGap);
		this.saveBtn = Button.builder(UiText.text("livetranslator.button.apply", "Apply"), btn -> saveAndApply())
				.bounds(rx, btnY, applyW, 20).build();
		this.addRenderableWidget(this.saveBtn);

		rx -= (openW + btnGap);
		this.addRenderableWidget(Button.builder(
						UiText.text("livetranslator.button.open_folder", "Open Folder"), btn -> {
			String rawFolder = packFolderBox != null ? packFolderBox.getValue().trim() : "";
			Path target = rawFolder.isEmpty()
					? this.minecraft.gameDirectory.toPath().resolve("resourcepacks")
					: this.minecraft.gameDirectory.toPath().resolve("resourcepacks")
							.resolve(TranslatorConfig.sanitizeFolderName(rawFolder));
			LiveTranslatorClient.openPackFolder(target);
		}).bounds(rx, btnY, openW, 20).build());

		rx -= (exportW + btnGap);
		this.exportBtn = Button.builder(UiText.text("livetranslator.button.export", "Export"), btn -> openExportScreen())
				.bounds(rx, btnY, exportW, 20).build();
		this.addRenderableWidget(this.exportBtn);

		updateSaveButtonState();
		rebuildFilteredAvailable();
	}

	private boolean hasRequiredFields() {
		return packFolderBox != null && !packFolderBox.getValue().trim().isEmpty()
				&& langCodeBox != null && TranslatorConfig.sanitizeLangCodeOrNull(langCodeBox.getValue()) != null
				&& langNameBox != null && !langNameBox.getValue().trim().isEmpty();
	}

	private void updateSaveButtonState() {
		if (this.saveBtn != null) {
			this.saveBtn.active = hasRequiredFields();
		}
		if (this.exportBtn != null) {
			this.exportBtn.active = canExportCurrentForm();
		}
	}

	private boolean canExportCurrentForm() {
		if (!hasRequiredFields() || this.minecraft == null) {
			return false;
		}
		String folder = TranslatorConfig.sanitizeFolderName(packFolderBox.getValue());
		String code = TranslatorConfig.sanitizeLangCode(langCodeBox.getValue());
		if (LiveTranslatorClient.config != null && LiveTranslatorClient.config.isConfigured()
				&& LiveTranslatorClient.packManager != null
				&& folder.equals(LiveTranslatorClient.packManager.getPackFolder())
				&& code.equals(LiveTranslatorClient.packManager.getLanguageCode())) {
			return true;
		}
		Path packRoot = this.minecraft.gameDirectory.toPath().resolve("resourcepacks").resolve(folder);
		return Files.isRegularFile(packRoot.resolve("pack.mcmeta"));
	}

	private void openExportScreen() {
		if (!canExportCurrentForm()) {
			return;
		}
		String folder = TranslatorConfig.sanitizeFolderName(packFolderBox.getValue());
		String code = TranslatorConfig.sanitizeLangCode(langCodeBox.getValue());
		String name = langNameBox.getValue().trim();
		Path packRoot = this.minecraft.gameDirectory.toPath().resolve("resourcepacks").resolve(folder);
		this.minecraft.gui.setScreen(new ExportPackScreen(this, packRoot, folder, code, name));
	}

	private Component bidiLabel() {
		return bidirectional
				? UiText.text("livetranslator.settings.bidi_on", "Bidirectional (RTL): ON")
				: UiText.text("livetranslator.settings.bidi_off", "Bidirectional (RTL): OFF");
	}

	private void rebuildFilteredAvailable() {
		filteredAvailable.clear();
		String q = lastRefSearch.trim().toLowerCase(Locale.ROOT);
		for (ReferenceLanguageManager.AvailableLang lang : availableLangs) {
			if (q.isEmpty()
					|| lang.code().toLowerCase(Locale.ROOT).contains(q)
					|| lang.displayName().toLowerCase(Locale.ROOT).contains(q)) {
				filteredAvailable.add(lang);
			}
		}
		int visibleRows = Math.max(1, availRefsH / ROW_H);
		int maxScroll = Math.max(0, filteredAvailable.size() - visibleRows);
		availRefScroll = Math.max(0, Math.min(availRefScroll, maxScroll));
	}

	private String currentDraftProjectKey() {
		if (packFolderBox == null || langCodeBox == null) {
			return null;
		}
		String folder = packFolderBox.getValue().trim();
		String code = TranslatorConfig.sanitizeLangCodeOrNull(langCodeBox.getValue());
		if (folder.isEmpty() || code == null) {
			return null;
		}
		return TranslatorConfig.projectKey(folder, code);
	}

	private List<String> defaultRefsForTarget(String targetLangCode) {
		String gameLang = (this.minecraft != null && this.minecraft.getLanguageManager() != null)
				? this.minecraft.getLanguageManager().getSelected()
				: "en_us";
		String clean = TranslatorConfig.sanitizeLangCodeOrNull(gameLang);
		if (clean != null && !clean.equals(targetLangCode)) {
			return List.of(clean);
		}
		return List.of("en_us");
	}

	private void applyDiscoveredPack(TranslationPackManager.DiscoveredPack pack) {
		// Stash current project's in-progress reference languages & RTL setting before switching
		String prevKey = currentDraftProjectKey();
		if (prevKey != null) {
			if (!this.selectedRefs.isEmpty()) {
				this.draftRefsByProject.put(prevKey, new ArrayList<>(this.selectedRefs));
			}
			this.draftBidiByProject.put(prevKey, this.bidirectional);
		}

		this.packFolderBox.setValue(pack.packFolder());
		this.langCodeBox.setValue(pack.languageCode());
		this.langNameBox.setValue(pack.languageName());
		this.langRegionBox.setValue(pack.languageRegion());

		String nextKey = TranslatorConfig.projectKey(pack.packFolder(), pack.languageCode());
		Boolean draftBidi = this.draftBidiByProject.get(nextKey);
		this.bidirectional = (draftBidi != null) ? draftBidi : pack.bidirectional();
		this.bidiBtn.setMessage(bidiLabel());

		// Switch Active Reference Languages to this pack's own saved/draft list (or clean default)
		List<String> nextRefs = this.draftRefsByProject.get(nextKey);
		if (nextRefs == null) {
			nextRefs = LiveTranslatorClient.config.getProjectReferenceLanguages(pack.packFolder(), pack.languageCode());
		}
		if (nextRefs == null || nextRefs.isEmpty()) {
			nextRefs = defaultRefsForTarget(pack.languageCode());
		}
		this.selectedRefs.clear();
		this.selectedRefs.addAll(nextRefs);
		this.activeRefScroll = 0;
		clampActiveRefScroll();

		// Also rescan custom ref_*.json inside the selected pack folder
		Path packRoot = this.minecraft.gameDirectory.toPath().resolve("resourcepacks").resolve(pack.packFolder());
		setAvailableLangs(ReferenceLanguageManager.discoverAvailableLanguages(this.minecraft, packRoot));
		rebuildFilteredAvailable();
	}

	private void saveAndApply() {
		if (!hasRequiredFields()) {
			return;
		}
		String folder = packFolderBox.getValue();
		String code = langCodeBox.getValue();
		String name = langNameBox.getValue();
		String region = langRegionBox.getValue();

		String prevFolder = LiveTranslatorClient.config.getPackFolder();
		String prevCode = LiveTranslatorClient.config.getLanguageCode();
		boolean packOrLangChanged = !TranslatorConfig.sanitizeFolderName(folder).equals(prevFolder)
				|| !TranslatorConfig.sanitizeLangCode(code).equals(prevCode);

		LiveTranslatorClient.applyProjectConfig(this.minecraft, folder, code, name, region, bidirectional, selectedRefs);

		if (this.openPopupKeysOnSave != null && !this.openPopupKeysOnSave.isEmpty()) {
			this.minecraft.gui.setScreen(new TranslatePopupScreen(this.parent, this.openPopupKeysOnSave));
		} else if (openBrowserOnSave) {
			this.minecraft.gui.setScreen(new TranslationBrowserScreen(this.parent, null));
		} else if (this.parent instanceof TranslationBrowserScreen browser) {
			browser.onProjectConfigApplied(packOrLangChanged);
			this.minecraft.gui.setScreen(browser);
		} else {
			this.minecraft.gui.setScreen(this.parent);
		}
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isEscape()) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.isLeftMouse()) {
			double mx = event.x();
			double my = event.y();

			int newPackScroll = this.packScrollbar.mouseClicked(mx, my);
			if (newPackScroll >= 0) {
				this.packScroll = newPackScroll;
				return true;
			}
			int newActiveScroll = this.activeRefScrollbar.mouseClicked(mx, my);
			if (newActiveScroll >= 0) {
				this.activeRefScroll = newActiveScroll;
				return true;
			}
			int newAvailScroll = this.availRefScrollbar.mouseClicked(mx, my);
			if (newAvailScroll >= 0) {
				this.availRefScroll = newAvailScroll;
				return true;
			}

			// Existing packs picker click
			int packRight = this.packScrollbar.isVisible() ? (this.packScrollbar.getTrackX() - 2) : (leftX + leftW);
			if (packsBoxH > 0 && mx >= leftX && mx < packRight && my >= packsBoxY && my < packsBoxY + packsBoxH) {
				int idx = packScroll + (int) ((my - packsBoxY) / ROW_H);
				if (idx >= 0 && idx < discoveredPacks.size()) {
					applyDiscoveredPack(discoveredPacks.get(idx));
					return true;
				}
			}

			// Active reference languages list click (Up / Remove)
			int activeRight = this.activeRefScrollbar.isVisible() ? (this.activeRefScrollbar.getTrackX() - 2) : (rightX + rightW);
			if (mx >= rightX && mx < activeRight && my >= activeRefsY && my < activeRefsY + activeRefsH) {
				int idx = activeRefScroll + (int) ((my - activeRefsY) / ROW_H);
				if (idx >= 0 && idx < selectedRefs.size()) {
					if (mx >= activeRight - 22) {
						if (selectedRefs.size() > 1) {
							selectedRefs.remove(idx);
							clampActiveRefScroll();
						}
						return true;
					} else if (mx >= activeRight - 42 && idx > 0) {
						String moved = selectedRefs.remove(idx);
						selectedRefs.add(idx - 1, moved);
						return true;
					}
				}
			}

			// Available languages toggle click
			int availRight = this.availRefScrollbar.isVisible() ? (this.availRefScrollbar.getTrackX() - 2) : (rightX + rightW);
			if (mx >= rightX && mx < availRight && my >= availRefsY && my < availRefsY + availRefsH) {
				int idx = availRefScroll + (int) ((my - availRefsY) / ROW_H);
				if (idx >= 0 && idx < filteredAvailable.size()) {
					String code = filteredAvailable.get(idx).code();
					if (selectedRefs.contains(code)) {
						if (selectedRefs.size() > 1) {
							selectedRefs.remove(code);
							clampActiveRefScroll();
						}
					} else {
						selectedRefs.add(code);
					}
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (event.isLeftMouse()) {
			int newPackScroll = this.packScrollbar.mouseDragged(event.y());
			if (newPackScroll >= 0) {
				this.packScroll = newPackScroll;
				return true;
			}
			int newActiveScroll = this.activeRefScrollbar.mouseDragged(event.y());
			if (newActiveScroll >= 0) {
				this.activeRefScroll = newActiveScroll;
				return true;
			}
			int newAvailScroll = this.availRefScrollbar.mouseDragged(event.y());
			if (newAvailScroll >= 0) {
				this.availRefScroll = newAvailScroll;
				return true;
			}
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		boolean handled = this.packScrollbar.mouseReleased();
		handled |= this.activeRefScrollbar.mouseReleased();
		handled |= this.availRefScrollbar.mouseReleased();
		if (handled) {
			return true;
		}
		return super.mouseReleased(event);
	}

	private void clampActiveRefScroll() {
		int visible = Math.max(1, activeRefsH / ROW_H);
		int maxScroll = Math.max(0, selectedRefs.size() - visible);
		activeRefScroll = Math.max(0, Math.min(activeRefScroll, maxScroll));
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		int delta = verticalAmount > 0 ? -1 : 1;
		if (packsBoxH > 0 && mouseX >= leftX && mouseX < leftX + leftW && mouseY >= packsBoxY && mouseY < packsBoxY + packsBoxH) {
			int visible = Math.max(1, packsBoxH / ROW_H);
			int maxScroll = Math.max(0, discoveredPacks.size() - visible);
			packScroll = Math.max(0, Math.min(packScroll + delta, maxScroll));
			return true;
		}
		if (mouseX >= rightX && mouseX < rightX + rightW && mouseY >= activeRefsY && mouseY < activeRefsY + activeRefsH) {
			int visible = Math.max(1, activeRefsH / ROW_H);
			int maxScroll = Math.max(0, selectedRefs.size() - visible);
			activeRefScroll = Math.max(0, Math.min(activeRefScroll + delta, maxScroll));
			return true;
		}
		if (mouseX >= rightX && mouseX < rightX + rightW && mouseY >= availRefsY && mouseY < availRefsY + availRefsH) {
			int visible = Math.max(1, availRefsH / ROW_H);
			int maxScroll = Math.max(0, filteredAvailable.size() - visible);
			availRefScroll = Math.max(0, Math.min(availRefScroll + delta * 3, maxScroll));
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

		// Header
		graphics.fill(0, 0, this.width, HEADER_H, 0xFF1B202C);
		graphics.fill(0, HEADER_H, this.width, HEADER_H + 1, 0xFF314056);
		graphics.text(font, UiText.str("livetranslator.settings.title", "Live Translator Settings"), 10, 10, 0xFF7CE8B5);

		// Footer bar
		graphics.fill(0, this.height - FOOTER_H, this.width, this.height, 0xFF1B202C);
		graphics.fill(0, this.height - FOOTER_H, this.width, this.height - FOOTER_H + 1, 0xFF314056);
		String footerText;
		int footerColor;
		if (!hasRequiredFields()) {
			footerText = UiText.str("livetranslator.settings.required_hint",
					"Fill in Pack Folder, Language Code, and Display Name to continue.");
			footerColor = 0xFFFFB74D;
		} else {
			footerText = UiText.str("livetranslator.export.output", "Output: %s",
					"resourcepacks/" + TranslatorConfig.sanitizeFolderName(packFolderBox.getValue()));
			footerColor = 0xFF9AA6B8;
		}
		int footerAvailW = (this.exportBtn != null ? this.exportBtn.getX() : this.width) - 18;
		if (footerAvailW >= 36) {
			String outputLabel = font.plainSubstrByWidth(footerText, footerAvailW);
			graphics.text(font, outputLabel, 10, this.height - FOOTER_H + 11, footerColor);
		}

		// Left column labels
		if (packsBoxH > 0) {
			String packsHeader = font.plainSubstrByWidth(
					UiText.str("livetranslator.settings.detected_packs", "Detected Packs (click to load):"), leftW);
			graphics.text(font, packsHeader, leftX, packsBoxY - 11, 0xFF8FD3FF);
			graphics.fill(leftX, packsBoxY, leftX + leftW, packsBoxY + packsBoxH, 0xFF141822);
			graphics.outline(leftX, packsBoxY, leftW, packsBoxH, 0xFF283244);

			int visible = Math.max(1, packsBoxH / ROW_H);
			this.packScrollbar.update(leftX + leftW - ScrollbarHelper.DEFAULT_WIDTH - 1, packsBoxY + 1,
					ScrollbarHelper.DEFAULT_WIDTH, packsBoxH - 2,
					discoveredPacks.size(), visible, packScroll);
			int packRightX = this.packScrollbar.isVisible()
					? (leftX + leftW - ScrollbarHelper.DEFAULT_WIDTH - 3)
					: (leftX + leftW - 1);

			graphics.enableScissor(leftX + 1, packsBoxY + 1, packRightX, packsBoxY + packsBoxH - 1);
			String curFolderTrim = packFolderBox.getValue().trim();
			String curFolderSanitized = curFolderTrim.isEmpty() ? "" : TranslatorConfig.sanitizeFolderName(curFolderTrim);
			String curCodeSanitized = TranslatorConfig.sanitizeLangCodeOrNull(langCodeBox.getValue());
			for (int i = 0; i < visible + 1; i++) {
				int idx = packScroll + i;
				if (idx >= discoveredPacks.size()) {
					break;
				}
				TranslationPackManager.DiscoveredPack p = discoveredPacks.get(idx);
				int ry = packsBoxY + i * ROW_H;
				boolean matches = !curFolderTrim.isEmpty()
						&& p.packFolder().equals(curFolderSanitized)
						&& p.languageCode().equals(curCodeSanitized);
				if (matches) {
					graphics.fill(leftX + 1, ry, packRightX, ry + ROW_H, 0xFF233B34);
				} else if (i % 2 == 1) {
					graphics.fill(leftX + 1, ry, packRightX, ry + ROW_H, 0xFF171C27);
				}
				String label = font.plainSubstrByWidth(p.packFolder() + " (" + p.languageCode() + ")", (packRightX - leftX) - 9);
				graphics.text(font, label, leftX + 5, ry + 4, matches ? 0xFF7CE8B5 : 0xFFD1D9E6);
			}
			graphics.disableScissor();
			this.packScrollbar.render(graphics, mx, my);
		} else {
			this.packScrollbar.update(0, 0, ScrollbarHelper.DEFAULT_WIDTH, 0, 0, 1, 0);
		}

		graphics.text(font, font.plainSubstrByWidth(
				UiText.str("livetranslator.settings.pack_folder", "Pack Folder"), leftW),
				leftX, packFolderBox.getY() - 10, 0xFFC0CAD8);
		graphics.text(font, font.plainSubstrByWidth(
				UiText.str("livetranslator.settings.lang_code_label", "Language Code (e.g. eo, cy_gb)"), leftW),
				leftX, langCodeBox.getY() - 10, 0xFFC0CAD8);
		graphics.text(font, font.plainSubstrByWidth(
				UiText.str("livetranslator.settings.display_name_label", "Language Display Name"), leftW),
				leftX, langNameBox.getY() - 10, 0xFFC0CAD8);
		graphics.text(font, font.plainSubstrByWidth(
				UiText.str("livetranslator.settings.region", "Region"), leftW),
				leftX, langRegionBox.getY() - 10, 0xFFC0CAD8);

		// Right column: Active Reference Languages
		graphics.text(font, font.plainSubstrByWidth(
				UiText.str("livetranslator.settings.active_refs", "Active Reference Languages (%s):", selectedRefs.size()), rightW),
				rightX, activeRefsY - 11, 0xFF7CE8B5);
		graphics.fill(rightX, activeRefsY, rightX + rightW, activeRefsY + activeRefsH, 0xFF141822);
		graphics.outline(rightX, activeRefsY, rightW, activeRefsH, 0xFF283244);

		int activeVisible = Math.max(1, activeRefsH / ROW_H);
		this.activeRefScrollbar.update(rightX + rightW - ScrollbarHelper.DEFAULT_WIDTH - 1, activeRefsY + 1,
				ScrollbarHelper.DEFAULT_WIDTH, activeRefsH - 2,
				selectedRefs.size(), activeVisible, activeRefScroll);
		int activeRightX = this.activeRefScrollbar.isVisible()
				? (rightX + rightW - ScrollbarHelper.DEFAULT_WIDTH - 3)
				: (rightX + rightW - 1);

		graphics.enableScissor(rightX + 1, activeRefsY + 1, activeRightX, activeRefsY + activeRefsH - 1);
		for (int i = 0; i < activeVisible + 1; i++) {
			int idx = activeRefScroll + i;
			if (idx >= selectedRefs.size()) {
				break;
			}
			String code = selectedRefs.get(idx);
			int ry = activeRefsY + i * ROW_H;
			if (i % 2 == 1) {
				graphics.fill(rightX + 1, ry, activeRightX, ry + ROW_H, 0xFF171C27);
			}
			String display = findDisplayName(code);
			String line = font.plainSubstrByWidth(code + "  —  " + display, Math.max(30, (activeRightX - rightX) - 48));
			graphics.text(font, line, rightX + 6, ry + 4, 0xFFE6ECF5);
			if (idx > 0) {
				graphics.text(font, "↑", activeRightX - 34, ry + 4, 0xFF8FD3FF);
			}
			graphics.text(font, "×", activeRightX - 14, ry + 4, selectedRefs.size() > 1 ? 0xFFFF8A80 : 0xFF475569);
		}
		graphics.disableScissor();
		this.activeRefScrollbar.render(graphics, mx, my);

		// Right column: Available languages picker
		graphics.text(font, font.plainSubstrByWidth(
				UiText.str("livetranslator.settings.toggle_refs", "Toggle Reference Languages:"), rightW),
				rightX, refSearchBox.getY() - 11, 0xFF8FD3FF);
		graphics.fill(rightX, availRefsY, rightX + rightW, availRefsY + availRefsH, 0xFF141822);
		graphics.outline(rightX, availRefsY, rightW, availRefsH, 0xFF283244);

		int availVisible = Math.max(1, availRefsH / ROW_H);
		this.availRefScrollbar.update(rightX + rightW - ScrollbarHelper.DEFAULT_WIDTH - 1, availRefsY + 1,
				ScrollbarHelper.DEFAULT_WIDTH, availRefsH - 2,
				filteredAvailable.size(), availVisible, availRefScroll);
		int availRightX = this.availRefScrollbar.isVisible()
				? (rightX + rightW - ScrollbarHelper.DEFAULT_WIDTH - 3)
				: (rightX + rightW - 1);

		graphics.enableScissor(rightX + 1, availRefsY + 1, availRightX, availRefsY + availRefsH - 1);
		for (int i = 0; i < availVisible + 1; i++) {
			int idx = availRefScroll + i;
			if (idx >= filteredAvailable.size()) {
				break;
			}
			ReferenceLanguageManager.AvailableLang lang = filteredAvailable.get(idx);
			int ry = availRefsY + i * ROW_H;
			boolean active = selectedRefs.contains(lang.code());
			if (active) {
				graphics.fill(rightX + 1, ry, availRightX, ry + ROW_H, 0xFF1D332C);
			} else if (i % 2 == 1) {
				graphics.fill(rightX + 1, ry, availRightX, ry + ROW_H, 0xFF171C27);
			}
			String mark = active ? "[✓] " : "[ ] ";
			String text = font.plainSubstrByWidth(mark + lang.code() + "  —  " + lang.displayName(), Math.max(30, (availRightX - rightX) - 9));
			graphics.text(font, text, rightX + 5, ry + 4, active ? 0xFF7CE8B5 : 0xFFD1D9E6);
		}
		graphics.disableScissor();
		this.availRefScrollbar.render(graphics, mx, my);

		super.extractRenderState(graphics);
	}

	private String findDisplayName(String code) {
		String cached = this.displayNameByCode.get(code);
		return cached != null ? cached : code.toUpperCase(Locale.ROOT);
	}
}
