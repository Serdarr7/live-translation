package com.livetranslator.client.gui;

import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.config.TranslatorConfig;
import com.livetranslator.client.lang.PackExporter;
import com.livetranslator.client.lang.PackIconConverter;
import com.livetranslator.client.lang.ReferenceLanguageManager;
import com.livetranslator.client.lang.TranslationPackManager;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Dedicated Export Resource Pack screen allowing translators to customize
 * the resource pack's ZIP name, pack.mcmeta description, and pack.png icon
 * (via native file picker or drag-and-drop) before exporting a clean release ZIP.
 */
public class ExportPackScreen extends Screen {
	private static final int HEADER_H = 28;
	private static final int FOOTER_H = 32;
	private static final AtomicInteger ICON_GEN = new AtomicInteger(0);

	private final Screen parent;
	private final Path packRoot;
	private final String packFolder;
	private final String languageCode;
	private final String languageDisplayName;

	private EditBox packNameBox;
	private EditBox descriptionBox;
	private Button chooseIconBtn;
	private Button removeIconBtn;
	private Button openExportsBtn;
	private Button exportBtn;

	private String draftPackName;
	private String draftDescription;
	private String initialDescription;
	private boolean descriptionEdited = false;

	private boolean pickingImage = false;
	private boolean loadingImage = false;
	private boolean exporting = false;
	private boolean screenOpen = false;
	private Path lastExportedZip = null;

	// Cached summary stats & wrapped description (avoid per-frame full-pack scans and font.split)
	private int cachedKeyCount = 0;
	private int cachedNsCount = 1;
	private int cachedModCount = 0;
	private String cachedDescRaw = null;
	private int cachedDescWidth = -1;
	private List<FormattedCharSequence> cachedDescLines = List.of();

	private PackIconConverter.IconInfo iconInfo = null;
	private TextureResources iconTexture = null;
	private Identifier iconId = null;

	private final ExportToastBanner exportBanner = new ExportToastBanner();
	private String footerStatus = null;
	private boolean footerStatusError = false;
	private long footerStatusUntilMs = 0L;

	// Layout coordinates
	private int contentX;
	private int contentW;
	private int previewY;
	private int previewH;
	private int iconSize;
	private int iconX;
	private int iconY;
	private int summaryY;
	private int summaryH;

	public ExportPackScreen(Screen parent) {
		this(parent,
				LiveTranslatorClient.packManager.getPackRoot(),
				LiveTranslatorClient.packManager.getPackFolder(),
				LiveTranslatorClient.packManager.getLanguageCode(),
				LiveTranslatorClient.packManager.getLanguageName());
	}

	public ExportPackScreen(Screen parent, Path packRoot, String packFolder, String languageCode, String languageDisplayName) {
		super(UiText.text("livetranslator.export.title", "Export Resource Pack"));
		this.parent = parent;
		this.packRoot = packRoot.toAbsolutePath().normalize();
		this.packFolder = TranslatorConfig.sanitizeFolderName(packFolder);
		this.languageCode = TranslatorConfig.sanitizeLangCode(languageCode);
		this.languageDisplayName = (languageDisplayName == null || languageDisplayName.isBlank())
				? this.languageCode
				: languageDisplayName.trim();

		String savedExportName = LiveTranslatorClient.config != null
				? LiveTranslatorClient.config.getProjectExportName(this.packFolder, this.languageCode)
				: null;
		this.draftPackName = (savedExportName != null && !savedExportName.isBlank())
				? savedExportName
				: PackExporter.defaultZipBaseName(this.packFolder, this.languageCode);

		String defaultDesc = this.languageDisplayName + " (" + this.languageCode + ") translation pack";
		this.initialDescription = TranslationPackManager.readPackDescription(this.packRoot, defaultDesc);
		this.draftDescription = this.initialDescription;
	}

	@Override
	protected void init() {
		this.screenOpen = true;
		refreshPackSummaryStats();
		int availH = this.height - HEADER_H - FOOTER_H;
		boolean compact = availH < 215;

		this.contentW = Math.min(460, Math.max(280, this.width - 24));
		this.contentX = (this.width - this.contentW) / 2;

		int curY = HEADER_H + (compact ? 6 : 12);

		// Top preview & icon card
		this.previewY = curY;
		this.iconSize = compact ? 50 : 64;
		this.previewH = this.iconSize + 12;
		this.iconX = this.contentX + 6;
		this.iconY = this.previewY + 6;

		int iconBtnX = this.iconX + this.iconSize + 10;
		int iconBtnY = this.previewY + this.previewH - 25;
		int chooseW = 94;
		int removeW = 58;
		this.chooseIconBtn = Button.builder(chooseIconLabel(), btn -> openImageChooser())
				.bounds(iconBtnX, iconBtnY, chooseW, 20).build();
		this.chooseIconBtn.active = !this.pickingImage;
		this.addRenderableWidget(this.chooseIconBtn);

		this.removeIconBtn = Button.builder(UiText.text("livetranslator.button.remove", "Remove"), btn -> removePackIcon())
				.bounds(iconBtnX + chooseW + 6, iconBtnY, removeW, 20).build();
		this.addRenderableWidget(this.removeIconBtn);

		curY += this.previewH + (compact ? 8 : 14);

		// Pack Name field (controls the exported .zip name)
		String prevName = (this.packNameBox != null) ? this.packNameBox.getValue() : this.draftPackName;
		this.packNameBox = new EditBox(this.font, this.contentX, curY + 11, this.contentW, 18,
				UiText.text("livetranslator.export.pack_name", "Pack Name"));
		this.packNameBox.setMaxLength(96);
		this.packNameBox.setValue(prevName);
		this.packNameBox.setHint(UiText.text("livetranslator.export.pack_name_hint", "e.g. %s",
				PackExporter.defaultZipBaseName(packFolder, languageCode)));
		this.packNameBox.setResponder(s -> {
			this.draftPackName = s;
			updateButtonStates();
		});
		this.addRenderableWidget(this.packNameBox);
		curY += compact ? 35 : 40;

		// Pack Description field (written to pack.mcmeta pack.description)
		String prevDesc = (this.descriptionBox != null) ? this.descriptionBox.getValue() : this.draftDescription;
		this.descriptionBox = new EditBox(this.font, this.contentX, curY + 11, this.contentW, 18,
				UiText.text("livetranslator.export.pack_description", "Pack Description"));
		this.descriptionBox.setMaxLength(256);
		this.descriptionBox.setValue(prevDesc);
		this.descriptionBox.setHint(UiText.text("livetranslator.export.pack_description_hint",
				"Enter a pack description..."));
		this.descriptionBox.setResponder(s -> {
			this.draftDescription = s;
			this.descriptionEdited = true;
		});
		this.addRenderableWidget(this.descriptionBox);
		curY += compact ? 34 : 40;

		// Summary box area in remaining vertical space
		int contentBottom = this.height - FOOTER_H - (compact ? 5 : 10);
		this.summaryY = curY;
		this.summaryH = Math.max(0, contentBottom - this.summaryY);

		// Footer buttons
		int btnY = this.height - FOOTER_H + 6;
		int closeW = 54;
		int exportW = 78;
		int openW = 86;
		int rx = this.width - 10;

		rx -= closeW;
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.close", "Close"), btn -> onClose())
				.bounds(rx, btnY, closeW, 20).build());

		rx -= (exportW + 6);
		this.exportBtn = Button.builder(exportBtnLabel(), btn -> triggerExport())
				.bounds(rx, btnY, exportW, 20).build();
		this.addRenderableWidget(this.exportBtn);

		rx -= (openW + 6);
		this.openExportsBtn = Button.builder(
						UiText.text("livetranslator.export.open_exports", "Open Exports"), btn -> {
			Path exportsDir = (this.lastExportedZip != null)
					? this.lastExportedZip.getParent()
					: this.packRoot.resolve(PackExporter.EXPORTS_DIR_NAME);
			LiveTranslatorClient.openPackFolder(exportsDir);
		}).bounds(rx, btnY, openW, 20).build();
		this.addRenderableWidget(this.openExportsBtn);

		reloadIconPreview();
		updateButtonStates();
	}

	private void refreshPackSummaryStats() {
		if (!isActiveManagedPack()) {
			this.cachedKeyCount = 0;
			this.cachedNsCount = 1;
			this.cachedModCount = 0;
			return;
		}
		this.cachedKeyCount = LiveTranslatorClient.packManager.size();
		Set<String> translatedNs = LiveTranslatorClient.packManager.getTranslatedNamespaces();
		this.cachedNsCount = Math.max(1, translatedNs.size());
		int mods = 0;
		for (String ns : translatedNs) {
			if (!ReferenceLanguageManager.VANILLA_NAMESPACE.equals(ns)) {
				mods++;
			}
		}
		this.cachedModCount = mods;
	}

	private Component chooseIconLabel() {
		if (this.loadingImage) {
			return UiText.text("livetranslator.export.loading_short", "Loading...");
		}
		return this.pickingImage
				? UiText.text("livetranslator.export.choosing", "Choosing...")
				: UiText.text("livetranslator.export.choose_image", "Choose Image...");
	}

	private Component exportBtnLabel() {
		return this.exporting
				? UiText.text("livetranslator.export.exporting", "Exporting...")
				: UiText.text("livetranslator.export.export_zip", "Export ZIP");
	}

	private void updateButtonStates() {
		boolean busyImg = this.pickingImage || this.loadingImage;
		if (this.chooseIconBtn != null) {
			this.chooseIconBtn.active = !busyImg;
			this.chooseIconBtn.setMessage(chooseIconLabel());
		}
		if (this.removeIconBtn != null) {
			this.removeIconBtn.active = !busyImg && this.iconInfo != null;
		}
		if (this.exportBtn != null) {
			this.exportBtn.active = !this.exporting;
			this.exportBtn.setMessage(exportBtnLabel());
		}
	}

	private void setFooterStatus(String msg, boolean error) {
		this.footerStatus = msg;
		this.footerStatusError = error;
		this.footerStatusUntilMs = System.currentTimeMillis() + 6000L;
	}

	private Path currentTargetZipPath() {
		return PackExporter.exportPathForName(this.packRoot, this.draftPackName, this.packFolder, this.languageCode);
	}

	private void openImageChooser() {
		if (this.pickingImage || this.loadingImage) {
			return;
		}
		this.pickingImage = true;
		updateButtonStates();
		LiveTranslatorClient.chooseImageFileAsync(this.minecraft, selectedFile -> {
			this.pickingImage = false;
			if (!this.screenOpen || this.minecraft == null || this.minecraft.gui.screen() != this) {
				return;
			}
			importPackIcon(selectedFile);
			updateButtonStates();
		}, () -> {
			this.pickingImage = false;
			if (this.screenOpen) {
				updateButtonStates();
			}
		}, err -> {
			this.pickingImage = false;
			if (this.screenOpen) {
				setFooterStatus(err, true);
				updateButtonStates();
			}
		});
	}

	private void importPackIcon(Path sourceImage) {
		if (sourceImage == null || this.loadingImage) {
			return;
		}
		this.loadingImage = true;
		setFooterStatus(UiText.str("livetranslator.crop.loading", "Loading image..."), false);
		updateButtonStates();
		Path targetPng = this.packRoot.resolve("pack.png");
		Thread.ofVirtual().name("livetranslator-load-icon").start(() -> {
			try {
				BufferedImage loaded = PackIconConverter.loadSourceImage(sourceImage);
				Runnable openCrop = () -> {
					this.loadingImage = false;
					if (!this.screenOpen || this.minecraft == null || this.minecraft.gui.screen() != this) {
						return;
					}
					updateButtonStates();
					this.minecraft.gui.setScreen(new ImageCropScreen(this, loaded, targetPng, info -> {
						setFooterStatus(UiText.str("livetranslator.export.icon_updated",
								"Updated pack.png (%sx%s)", info.width(), info.height()), false);
					}));
				};
				if (this.minecraft != null) {
					this.minecraft.execute(openCrop);
				} else {
					openCrop.run();
				}
			} catch (Exception e) {
				LiveTranslatorClient.LOGGER.warn("Failed to load pack icon from {}", sourceImage, e);
				String msg = (e.getMessage() != null && !e.getMessage().isBlank())
						? e.getMessage()
						: UiText.str("livetranslator.export.icon_read_error", "Could not read image file");
				Runnable onErr = () -> {
					this.loadingImage = false;
					if (this.screenOpen) {
						setFooterStatus(msg, true);
						updateButtonStates();
					}
				};
				if (this.minecraft != null) {
					this.minecraft.execute(onErr);
				} else {
					onErr.run();
				}
			}
		});
	}

	private void removePackIcon() {
		Path targetPng = this.packRoot.resolve("pack.png");
		try {
			Files.deleteIfExists(targetPng);
			releaseIconTexture();
			this.iconInfo = null;
			setFooterStatus(UiText.str("livetranslator.export.icon_removed", "Removed pack.png"), false);
		} catch (IOException e) {
			LiveTranslatorClient.LOGGER.warn("Failed to remove {}", targetPng, e);
			setFooterStatus(UiText.str("livetranslator.export.icon_remove_error", "Could not remove pack.png"), true);
		}
		updateButtonStates();
	}

	private void reloadIconPreview() {
		releaseIconTexture();
		Path packPng = this.packRoot.resolve("pack.png");
		this.iconInfo = PackIconConverter.readIconInfo(packPng);
		if (this.iconInfo == null || this.minecraft == null) {
			return;
		}
		try (InputStream in = Files.newInputStream(packPng);
			 NativeImage nativeImage = NativeImage.read(in)) {
			Identifier id = Identifier.fromNamespaceAndPath(
					LiveTranslatorClient.MOD_ID,
					"export_pack_icon_" + ICON_GEN.incrementAndGet());
			TextureResources tex = TextureResources.from2dImage(id::toString, nativeImage);
			this.minecraft.getTextureManager().registerProvider(id, new ExternalTextureProvider(tex));
			this.iconTexture = tex;
			this.iconId = id;
		} catch (Exception e) {
			LiveTranslatorClient.LOGGER.warn("Could not load pack.png preview from {}", packPng, e);
			releaseIconTexture();
		}
	}

	private void releaseIconTexture() {
		if (this.iconTexture != null) {
			try {
				if (this.minecraft != null && this.iconId != null) {
					this.minecraft.getTextureManager().release(this.iconId);
				}
			} catch (Exception ignored) {
			}
			try {
				this.iconTexture.close();
			} catch (Exception ignored) {
			}
			this.iconTexture = null;
			this.iconId = null;
		}
	}

	private boolean isActiveManagedPack() {
		return LiveTranslatorClient.packManager != null
				&& LiveTranslatorClient.packManager.getPackRoot() != null
				&& this.packRoot.equals(LiveTranslatorClient.packManager.getPackRoot().toAbsolutePath().normalize());
	}

	private void persistMetadata() throws IOException {
		String fallbackBase = PackExporter.defaultZipBaseName(this.packFolder, this.languageCode);
		String safeExportName = PackExporter.sanitizeExportName(this.draftPackName, fallbackBase);
		if (LiveTranslatorClient.config != null) {
			if (safeExportName.equals(fallbackBase)) {
				LiveTranslatorClient.config.setProjectExportName(this.packFolder, this.languageCode, "");
			} else {
				LiveTranslatorClient.config.setProjectExportName(this.packFolder, this.languageCode, safeExportName);
			}
		}

		if (this.descriptionEdited) {
			String desc = this.draftDescription == null ? "" : this.draftDescription.trim();
			String defaultDesc = this.languageDisplayName + " (" + this.languageCode + ") translation pack";
			String effectiveDesc = desc.isEmpty() ? defaultDesc : desc;
			if (!effectiveDesc.equals(this.initialDescription)) {
				if (isActiveManagedPack()) {
					LiveTranslatorClient.packManager.setPackDescription(desc);
				} else if (Files.isRegularFile(this.packRoot.resolve("pack.mcmeta"))) {
					TranslationPackManager.writePackDescription(this.packRoot, effectiveDesc);
				}
				this.initialDescription = effectiveDesc;
			}
			this.descriptionEdited = false;
		}
	}

	private void triggerExport() {
		if (this.exporting) {
			return;
		}
		try {
			persistMetadata();
		} catch (IOException e) {
			LiveTranslatorClient.LOGGER.error("Failed to save pack metadata before export", e);
			String msg = (e.getMessage() != null && !e.getMessage().isBlank())
					? e.getMessage()
					: UiText.str("livetranslator.export.mcmeta_error", "Failed to save pack.mcmeta");
			this.exportBanner.showError(msg);
			setFooterStatus(msg, true);
			return;
		}

		Path targetZip = currentTargetZipPath();
		this.exporting = true;
		updateButtonStates();

		// ExportPackScreen already shows its own interactive ExportToastBanner, so suppress duplicate SystemToast
		LiveTranslatorClient.exportPackAsync(this.minecraft, this.packRoot, this.packFolder, this.languageCode,
				targetZip, false,
				result -> {
					this.exporting = false;
					this.lastExportedZip = result.zipPath();
					if (this.screenOpen) {
						updateButtonStates();
						this.exportBanner.showSuccess(result);
						setFooterStatus(UiText.str("livetranslator.export.banner.success", "Exported %s",
								result.zipPath().getFileName().toString()), false);
					}
				},
				err -> {
					this.exporting = false;
					if (this.screenOpen) {
						updateButtonStates();
						this.exportBanner.showError(err);
						setFooterStatus(err, true);
					}
				});
	}

	@Override
	public void onFilesDrop(List<Path> files) {
		if (files == null || files.isEmpty()) {
			return;
		}
		for (Path path : files) {
			if (path != null && Files.isRegularFile(path)) {
				importPackIcon(path);
				return;
			}
		}
	}

	@Override
	public void removed() {
		this.screenOpen = false;
		releaseIconTexture();
		super.removed();
	}

	@Override
	public void onClose() {
		try {
			persistMetadata();
		} catch (IOException ignored) {
		}
		releaseIconTexture();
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
			if (this.exportBanner.mouseClicked(event.x(), event.y())) {
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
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
		graphics.text(font, UiText.str("livetranslator.export.title", "Export Resource Pack"), 10, 10, 0xFF7CE8B5);
		String headerRight = this.packFolder + " (" + this.languageCode + ")";
		int hrW = font.width(headerRight);
		if (this.width - hrW - 10 > 150) {
			graphics.text(font, headerRight, this.width - hrW - 10, 10, 0xFF8FA0B5);
		}

		// Preview card (icon + live pack name & description preview)
		graphics.fill(contentX, previewY, contentX + contentW, previewY + previewH, 0xFF141822);
		graphics.outline(contentX, previewY, contentW, previewH, 0xFF283244);

		// Square pack.png icon frame
		graphics.fill(iconX, iconY, iconX + iconSize, iconY + iconSize, 0xFF0E121A);
		if (this.iconId != null && this.iconTexture != null) {
			graphics.blit(GuiPipeline.TEXTURED, this.iconId, iconX, iconY, 0.0F, 0.0F,
					iconSize, iconSize, iconSize, iconSize);
			graphics.outline(iconX, iconY, iconSize, iconSize, 0xFF4CAF7D);
		} else {
			graphics.outline(iconX, iconY, iconSize, iconSize, 0xFF36455E);
			graphics.centeredText(font, UiText.str("livetranslator.export.no_icon", "No Icon"),
					iconX + iconSize / 2, iconY + iconSize / 2 - 9, 0xFF6B7B90);
			graphics.centeredText(font, "pack.png", iconX + iconSize / 2, iconY + iconSize / 2 + 2, 0xFF4D5C70);
		}

		// Live resource pack name + description preview beside the icon
		int infoX = iconX + iconSize + 10;
		int infoW = Math.max(60, (contentX + contentW - 8) - infoX);
		Path targetZip = currentTargetZipPath();
		String previewName = font.plainSubstrByWidth(targetZip.getFileName().toString(), infoW);
		graphics.text(font, previewName, infoX, previewY + 7, 0xFFFFFFFF);

		String rawDesc = (this.draftDescription == null || this.draftDescription.isBlank())
				? (this.languageDisplayName + " (" + this.languageCode + ") translation pack")
				: this.draftDescription.trim();
		if (!rawDesc.equals(this.cachedDescRaw) || infoW != this.cachedDescWidth) {
			this.cachedDescRaw = rawDesc;
			this.cachedDescWidth = infoW;
			this.cachedDescLines = font.split(Component.literal(rawDesc), infoW);
		}
		int maxDescLines = (previewH >= 72) ? 2 : 1;
		for (int i = 0; i < Math.min(maxDescLines, this.cachedDescLines.size()); i++) {
			graphics.text(font, this.cachedDescLines.get(i), infoX, previewY + 19 + i * 10, 0xFFB8C6D8);
		}

		// Icon info to the right of Remove button (only when an icon exists)
		if (this.removeIconBtn != null && this.iconInfo != null) {
			int hintX = this.removeIconBtn.getX() + this.removeIconBtn.getWidth() + 8;
			int hintAvail = (contentX + contentW - 8) - hintX;
			if (hintAvail >= 48) {
				String hintText = this.iconInfo.width() + "x" + this.iconInfo.height() + " PNG · "
						+ ExportToastBanner.formatSize(this.iconInfo.sizeBytes());
				graphics.text(font, font.plainSubstrByWidth(hintText, hintAvail),
						hintX, this.removeIconBtn.getY() + 6, 0xFF7CE8B5);
			}
		}

		// Form field labels
		if (this.packNameBox != null) {
			graphics.text(font, UiText.str("livetranslator.export.pack_name", "Pack Name"),
					contentX, this.packNameBox.getY() - 10, 0xFFC0CAD8);
		}
		if (this.descriptionBox != null) {
			graphics.text(font, UiText.str("livetranslator.export.pack_description", "Pack Description"),
					contentX, this.descriptionBox.getY() - 10, 0xFFC0CAD8);
		}

		// Compact export summary panel if vertical space permits
		if (this.summaryH >= 22) {
			int boxH = Math.min(this.summaryH, 48);
			graphics.fill(contentX, summaryY, contentX + contentW, summaryY + boxH, 0xFF141822);
			graphics.outline(contentX, summaryY, contentW, boxH, 0xFF283244);

			String relOut = UiText.str("livetranslator.export.output", "Output: %s",
					"resourcepacks/" + this.packFolder + "/exports/" + targetZip.getFileName());
			graphics.text(font, font.plainSubstrByWidth(relOut, contentW - 14), contentX + 7, summaryY + 6, 0xFF8FD3FF);

			if (boxH >= 32) {
				String bundleFiles = "pack.mcmeta" + (this.iconInfo != null ? ", pack.png" : "") + ", assets/";
				String bundleLine = UiText.str("livetranslator.export.bundles", "Bundles: %s", bundleFiles);
				graphics.text(font, font.plainSubstrByWidth(bundleLine, contentW - 14),
						contentX + 7, summaryY + 19, 0xFF9AA6B8);
			}
			if (boxH >= 44 && isActiveManagedPack()) {
				String keyPart = this.cachedKeyCount == 1
						? UiText.str("livetranslator.export.key_one", "1 translated key")
						: UiText.str("livetranslator.export.key_many", "%s translated keys", this.cachedKeyCount);
				String nsPart = this.cachedNsCount == 1
						? UiText.str("livetranslator.export.namespace_one", "1 namespace")
						: UiText.str("livetranslator.export.namespace_many", "%s namespaces", this.cachedNsCount);
				String modPart = this.cachedModCount == 1
						? UiText.str("livetranslator.export.mod_one", "1 mod")
						: UiText.str("livetranslator.export.mod_many", "%s mods", this.cachedModCount);
				String statsLine = UiText.str("livetranslator.export.stats", "%s across %s (%s)", keyPart, nsPart, modPart);
				graphics.text(font, font.plainSubstrByWidth(statsLine, contentW - 14),
						contentX + 7, summaryY + 32, 0xFF7CE8B5);
			}
		}

		// Footer bar
		graphics.fill(0, this.height - FOOTER_H, this.width, this.height, 0xFF1B202C);
		graphics.fill(0, this.height - FOOTER_H, this.width, this.height - FOOTER_H + 1, 0xFF314056);

		int footerMaxW = Math.max(40, (this.openExportsBtn != null ? this.openExportsBtn.getX() : this.width) - 18);
		if (this.footerStatus != null && System.currentTimeMillis() < this.footerStatusUntilMs) {
			String shown = font.plainSubstrByWidth(this.footerStatus, footerMaxW);
			graphics.text(font, shown, 10, this.height - FOOTER_H + 11,
					this.footerStatusError ? 0xFFFF8A80 : 0xFF7CE8B5);
		}

		super.extractRenderState(graphics);

		this.exportBanner.render(graphics, font, this.width - 10, this.height - FOOTER_H - 50,
				Math.min(360, Math.max(180, this.width - 20)), mx, my);
	}
}
