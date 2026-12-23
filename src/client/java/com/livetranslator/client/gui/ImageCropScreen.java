package com.livetranslator.client.gui;

import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.lang.PackIconConverter;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Interactive square image cropper for creating a crisp, metadata-free {@code pack.png}.
 * Supports dragging the square crop region, resizing via any corner handle, zooming with the
 * scroll wheel, and viewing a real-time square icon preview before applying.
 */
public class ImageCropScreen extends Screen {
	private enum DragMode {
		NONE,
		MOVE,
		RESIZE_NW,
		RESIZE_NE,
		RESIZE_SW,
		RESIZE_SE
	}

	private static final int HEADER_H = 28;
	private static final int FOOTER_H = 32;
	private static final int HANDLE_HIT_RADIUS = 8;
	private static final int PREVIEW_MAX_TEX_DIM = 1024;
	private static final AtomicInteger TEX_GEN = new AtomicInteger(0);

	private final Screen parent;
	private final Path targetPackPng;
	private final BufferedImage sourceImage;
	private final int srcW;
	private final int srcH;
	private final Consumer<PackIconConverter.IconInfo> onApplied;

	private TextureResources previewTexture;
	private Identifier previewTexId;
	private int previewTexW;
	private int previewTexH;

	// Crop square in source-image pixel coordinates
	private double cropX;
	private double cropY;
	private double cropSide;

	// Drag state
	private DragMode dragMode = DragMode.NONE;
	private double dragStartMouseX;
	private double dragStartMouseY;
	private double dragStartCropX;
	private double dragStartCropY;
	private double resizeAnchorX;
	private double resizeAnchorY;

	// Layout coordinates (computed on init/render)
	private int canvasX;
	private int canvasY;
	private int canvasW;
	private int canvasH;
	private int sideX;
	private int sideW;
	private int previewBoxSize;
	private int resetBtnY;
	private int imgDrawX;
	private int imgDrawY;
	private int imgDrawW;
	private int imgDrawH;
	private double drawScale = 1.0;

	private String errorMessage = null;

	public ImageCropScreen(Screen parent,
						   BufferedImage sourceImage,
						   Path targetPackPng,
						   Consumer<PackIconConverter.IconInfo> onApplied) {
		super(UiText.text("livetranslator.crop.title", "Crop Pack Icon"));
		this.parent = parent;
		this.sourceImage = sourceImage;
		this.srcW = sourceImage.getWidth();
		this.srcH = sourceImage.getHeight();
		this.targetPackPng = targetPackPng;
		this.onApplied = onApplied;
		resetCrop();
	}

	private double minCropSide() {
		double maxSide = Math.min(srcW, srcH);
		return Math.min(maxSide, Math.max(16.0, maxSide * 0.08));
	}

	private void resetCrop() {
		double side = Math.min(srcW, srcH);
		this.cropSide = side;
		this.cropX = (srcW - side) / 2.0;
		this.cropY = (srcH - side) / 2.0;
	}

	private void clampCrop() {
		double maxSide = Math.min(srcW, srcH);
		double minSide = minCropSide();
		this.cropSide = Math.max(minSide, Math.min(maxSide, this.cropSide));
		this.cropX = Math.max(0.0, Math.min(srcW - this.cropSide, this.cropX));
		this.cropY = Math.max(0.0, Math.min(srcH - this.cropSide, this.cropY));
	}

	@Override
	protected void init() {
		int margin = 12;
		this.sideW = Math.min(126, Math.max(96, this.width / 4));
		int gap = 12;
		this.canvasX = margin;
		this.canvasY = HEADER_H + 10;
		this.canvasW = Math.max(120, this.width - margin * 2 - this.sideW - gap);
		this.canvasH = Math.max(100, this.height - HEADER_H - FOOTER_H - 20);
		this.sideX = this.canvasX + this.canvasW + gap;

		computeImageDrawBounds();
		ensurePreviewTextureLoaded();

		this.previewBoxSize = Math.min(72, Math.max(32, Math.min(this.sideW - 20, this.canvasH - 76)));
		int pvY = this.canvasY + 20;
		int infoY = pvY + this.previewBoxSize + 8;
		int resetW = Math.min(72, this.sideW - 16);
		int resetX = this.sideX + (this.sideW - resetW) / 2;
		this.resetBtnY = Math.max(pvY + this.previewBoxSize + 6,
				Math.min(infoY + 28, this.canvasY + this.canvasH - 24));
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.reset", "Reset"), btn -> resetCrop())
				.bounds(resetX, this.resetBtnY, resetW, 20).build());

		int btnY = this.height - FOOTER_H + 6;
		int cancelW = 60;
		int applyW = 60;
		int rx = this.width - 10;

		rx -= cancelW;
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.cancel", "Cancel"), btn -> onClose())
				.bounds(rx, btnY, cancelW, 20).build());

		rx -= (applyW + 6);
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.apply", "Apply"), btn -> applyCrop())
				.bounds(rx, btnY, applyW, 20).build());
	}

	private void computeImageDrawBounds() {
		int pad = 6;
		int availW = Math.max(16, this.canvasW - pad * 2);
		int availH = Math.max(16, this.canvasH - pad * 2);
		double sx = availW / (double) srcW;
		double sy = availH / (double) srcH;
		this.drawScale = Math.min(sx, sy);
		this.imgDrawW = Math.max(1, (int) Math.round(srcW * this.drawScale));
		this.imgDrawH = Math.max(1, (int) Math.round(srcH * this.drawScale));
		this.imgDrawX = this.canvasX + (this.canvasW - this.imgDrawW) / 2;
		this.imgDrawY = this.canvasY + (this.canvasH - this.imgDrawH) / 2;
	}

	private void ensurePreviewTextureLoaded() {
		if (this.previewTexture != null || this.minecraft == null) {
			return;
		}
		try {
			PackIconConverter.PreviewData data = PackIconConverter.encodePreviewPng(this.sourceImage, PREVIEW_MAX_TEX_DIM);
			try (NativeImage nativeImg = NativeImage.read(new ByteArrayInputStream(data.pngBytes()))) {
				Identifier id = Identifier.fromNamespaceAndPath(
						LiveTranslatorClient.MOD_ID,
						"crop_source_" + TEX_GEN.incrementAndGet());
				TextureResources tex = TextureResources.from2dImage(id::toString, nativeImg);
				this.minecraft.getTextureManager().registerProvider(id, new ExternalTextureProvider(tex));
				this.previewTexture = tex;
				this.previewTexId = id;
				this.previewTexW = data.width();
				this.previewTexH = data.height();
			}
		} catch (Exception e) {
			LiveTranslatorClient.LOGGER.error("Failed to create GPU preview texture for cropper", e);
			this.errorMessage = UiText.str("livetranslator.crop.error_preview", "Could not display image preview");
		}
	}

	private void releasePreviewTexture() {
		if (this.previewTexture != null) {
			try {
				if (this.minecraft != null && this.previewTexId != null) {
					this.minecraft.getTextureManager().release(this.previewTexId);
				}
			} catch (Exception ignored) {
			}
			try {
				this.previewTexture.close();
			} catch (Exception ignored) {
			}
			this.previewTexture = null;
			this.previewTexId = null;
		}
	}

	private void applyCrop() {
		int cx = (int) Math.round(this.cropX);
		int cy = (int) Math.round(this.cropY);
		int cs = Math.max(1, (int) Math.round(this.cropSide));
		try {
			PackIconConverter.IconInfo info = PackIconConverter.convertToPackPng(
					this.sourceImage, this.targetPackPng, cx, cy, cs);
			releasePreviewTexture();
			if (this.onApplied != null) {
				this.onApplied.accept(info);
			}
			this.minecraft.gui.setScreen(this.parent);
		} catch (IOException e) {
			LiveTranslatorClient.LOGGER.error("Failed to save cropped pack.png", e);
			this.errorMessage = (e.getMessage() != null && !e.getMessage().isBlank())
					? e.getMessage()
					: UiText.str("livetranslator.crop.error_save", "Failed to save pack.png");
		}
	}

	private int cropScreenX() {
		return this.imgDrawX + (int) Math.round(this.cropX * this.drawScale);
	}

	private int cropScreenY() {
		return this.imgDrawY + (int) Math.round(this.cropY * this.drawScale);
	}

	private int cropScreenSize() {
		return Math.max(8, (int) Math.round(this.cropSide * this.drawScale));
	}

	private DragMode hitTestHandle(double mx, double my) {
		int bx = cropScreenX();
		int by = cropScreenY();
		int bs = cropScreenSize();
		if (near(mx, my, bx, by)) {
			return DragMode.RESIZE_NW;
		}
		if (near(mx, my, bx + bs, by)) {
			return DragMode.RESIZE_NE;
		}
		if (near(mx, my, bx, by + bs)) {
			return DragMode.RESIZE_SW;
		}
		if (near(mx, my, bx + bs, by + bs)) {
			return DragMode.RESIZE_SE;
		}
		return DragMode.NONE;
	}

	private static boolean near(double mx, double my, int cx, int cy) {
		return Math.abs(mx - cx) <= HANDLE_HIT_RADIUS && Math.abs(my - cy) <= HANDLE_HIT_RADIUS;
	}

	@Override
	public void removed() {
		releasePreviewTexture();
		super.removed();
	}

	@Override
	public void onClose() {
		releasePreviewTexture();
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

			DragMode handle = hitTestHandle(mx, my);
			if (handle != DragMode.NONE) {
				this.dragMode = handle;
				switch (handle) {
					case RESIZE_SE -> {
						this.resizeAnchorX = this.cropX;
						this.resizeAnchorY = this.cropY;
					}
					case RESIZE_NW -> {
						this.resizeAnchorX = this.cropX + this.cropSide;
						this.resizeAnchorY = this.cropY + this.cropSide;
					}
					case RESIZE_NE -> {
						this.resizeAnchorX = this.cropX;
						this.resizeAnchorY = this.cropY + this.cropSide;
					}
					case RESIZE_SW -> {
						this.resizeAnchorX = this.cropX + this.cropSide;
						this.resizeAnchorY = this.cropY;
					}
					default -> {
					}
				}
				return true;
			}

			int bx = cropScreenX();
			int by = cropScreenY();
			int bs = cropScreenSize();
			if (mx >= bx && mx <= bx + bs && my >= by && my <= by + bs) {
				this.dragMode = DragMode.MOVE;
				this.dragStartMouseX = mx;
				this.dragStartMouseY = my;
				this.dragStartCropX = this.cropX;
				this.dragStartCropY = this.cropY;
				return true;
			}

			// Clicking elsewhere on the image recenters the crop square there and starts dragging
			if (mx >= this.imgDrawX && mx <= this.imgDrawX + this.imgDrawW
					&& my >= this.imgDrawY && my <= this.imgDrawY + this.imgDrawH) {
				double clickSrcX = (mx - this.imgDrawX) / this.drawScale;
				double clickSrcY = (my - this.imgDrawY) / this.drawScale;
				this.cropX = clickSrcX - this.cropSide / 2.0;
				this.cropY = clickSrcY - this.cropSide / 2.0;
				clampCrop();
				this.dragMode = DragMode.MOVE;
				this.dragStartMouseX = mx;
				this.dragStartMouseY = my;
				this.dragStartCropX = this.cropX;
				this.dragStartCropY = this.cropY;
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (event.isLeftMouse() && this.dragMode != DragMode.NONE) {
			double mx = event.x();
			double my = event.y();
			double minSide = minCropSide();

			switch (this.dragMode) {
				case MOVE -> {
					this.cropX = this.dragStartCropX + (mx - this.dragStartMouseX) / this.drawScale;
					this.cropY = this.dragStartCropY + (my - this.dragStartMouseY) / this.drawScale;
					clampCrop();
				}
				case RESIZE_SE -> {
					double px = (mx - this.imgDrawX) / this.drawScale;
					double py = (my - this.imgDrawY) / this.drawScale;
					double maxAllowed = Math.min(srcW - resizeAnchorX, srcH - resizeAnchorY);
					double side = Math.max(px - resizeAnchorX, py - resizeAnchorY);
					side = Math.max(minSide, Math.min(maxAllowed, side));
					this.cropX = resizeAnchorX;
					this.cropY = resizeAnchorY;
					this.cropSide = side;
				}
				case RESIZE_NW -> {
					double px = (mx - this.imgDrawX) / this.drawScale;
					double py = (my - this.imgDrawY) / this.drawScale;
					double maxAllowed = Math.min(resizeAnchorX, resizeAnchorY);
					double side = Math.max(resizeAnchorX - px, resizeAnchorY - py);
					side = Math.max(minSide, Math.min(maxAllowed, side));
					this.cropX = resizeAnchorX - side;
					this.cropY = resizeAnchorY - side;
					this.cropSide = side;
				}
				case RESIZE_NE -> {
					double px = (mx - this.imgDrawX) / this.drawScale;
					double py = (my - this.imgDrawY) / this.drawScale;
					double maxAllowed = Math.min(srcW - resizeAnchorX, resizeAnchorY);
					double side = Math.max(px - resizeAnchorX, resizeAnchorY - py);
					side = Math.max(minSide, Math.min(maxAllowed, side));
					this.cropX = resizeAnchorX;
					this.cropY = resizeAnchorY - side;
					this.cropSide = side;
				}
				case RESIZE_SW -> {
					double px = (mx - this.imgDrawX) / this.drawScale;
					double py = (my - this.imgDrawY) / this.drawScale;
					double maxAllowed = Math.min(resizeAnchorX, srcH - resizeAnchorY);
					double side = Math.max(resizeAnchorX - px, py - resizeAnchorY);
					side = Math.max(minSide, Math.min(maxAllowed, side));
					this.cropX = resizeAnchorX - side;
					this.cropY = resizeAnchorY;
					this.cropSide = side;
				}
				default -> {
				}
			}
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (this.dragMode != DragMode.NONE) {
			this.dragMode = DragMode.NONE;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (mouseX >= this.canvasX && mouseX < this.canvasX + this.canvasW
				&& mouseY >= this.canvasY && mouseY < this.canvasY + this.canvasH) {
			double centerX = this.cropX + this.cropSide / 2.0;
			double centerY = this.cropY + this.cropSide / 2.0;
			double factor = verticalAmount > 0 ? 0.90 : 1.11;
			double newSide = this.cropSide * factor;
			double maxSide = Math.min(srcW, srcH);
			newSide = Math.max(minCropSide(), Math.min(maxSide, newSide));
			this.cropSide = newSide;
			this.cropX = centerX - newSide / 2.0;
			this.cropY = centerY - newSide / 2.0;
			clampCrop();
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
		graphics.text(font, UiText.str("livetranslator.crop.title", "Crop Pack Icon"), 10, 10, 0xFF7CE8B5);
		String srcTag = UiText.str("livetranslator.crop.source_size", "%sx%s source", srcW, srcH);
		graphics.text(font, srcTag, this.width - font.width(srcTag) - 10, 10, 0xFF8FA0B5);

		// Main crop canvas frame
		graphics.fill(canvasX, canvasY, canvasX + canvasW, canvasY + canvasH, 0xFF0D1017);
		graphics.outline(canvasX, canvasY, canvasW, canvasH, 0xFF283244);

		if (this.previewTexId != null && this.previewTexture != null) {
			// Subtle checkerboard behind image so transparent regions are clearly visible
			drawCheckerboard(graphics, imgDrawX, imgDrawY, imgDrawW, imgDrawH);

			// Full image rendered without stretching
			graphics.blit(GuiPipeline.TEXTURED, this.previewTexId,
					imgDrawX, imgDrawY, 0.0F, 0.0F,
					imgDrawW, imgDrawH, imgDrawW, imgDrawH);

			int bx = cropScreenX();
			int by = cropScreenY();
			int bs = cropScreenSize();
			int imgRight = imgDrawX + imgDrawW;
			int imgBottom = imgDrawY + imgDrawH;
			int bx2 = Math.min(imgRight, bx + bs);
			int by2 = Math.min(imgBottom, by + bs);
			int bx1 = Math.max(imgDrawX, bx);
			int by1 = Math.max(imgDrawY, by);

			// Darkened scrim outside the square selection
			int scrim = 0xAA0A0D14;
			if (by1 > imgDrawY) {
				graphics.fill(imgDrawX, imgDrawY, imgRight, by1, scrim);
			}
			if (by2 < imgBottom) {
				graphics.fill(imgDrawX, by2, imgRight, imgBottom, scrim);
			}
			if (bx1 > imgDrawX) {
				graphics.fill(imgDrawX, by1, bx1, by2, scrim);
			}
			if (bx2 < imgRight) {
				graphics.fill(bx2, by1, imgRight, by2, scrim);
			}

			// Subtle 3x3 rule-of-thirds grid inside crop square
			if (bs >= 24) {
				int gridColor = 0x44FFFFFF;
				int t1x = bx + bs / 3;
				int t2x = bx + (bs * 2) / 3;
				int t1y = by + bs / 3;
				int t2y = by + (bs * 2) / 3;
				graphics.fill(t1x, by + 1, t1x + 1, by + bs - 1, gridColor);
				graphics.fill(t2x, by + 1, t2x + 1, by + bs - 1, gridColor);
				graphics.fill(bx + 1, t1y, bx + bs - 1, t1y + 1, gridColor);
				graphics.fill(bx + 1, t2y, bx + bs - 1, t2y + 1, gridColor);
			}

			// Crisp square selection border + 4 draggable corner handles
			graphics.outline(bx, by, bs, bs, 0xFF7CE8B5);
			DragMode hovered = (this.dragMode != DragMode.NONE) ? this.dragMode : hitTestHandle(mx, my);
			drawCornerHandle(graphics, bx, by, hovered == DragMode.RESIZE_NW);
			drawCornerHandle(graphics, bx + bs, by, hovered == DragMode.RESIZE_NE);
			drawCornerHandle(graphics, bx, by + bs, hovered == DragMode.RESIZE_SW);
			drawCornerHandle(graphics, bx + bs, by + bs, hovered == DragMode.RESIZE_SE);
		} else {
			graphics.centeredText(font, this.errorMessage != null
							? this.errorMessage
							: UiText.str("livetranslator.crop.loading", "Loading image..."),
					canvasX + canvasW / 2, canvasY + canvasH / 2 - 4, 0xFFFF8A80);
		}

		// Right sidebar: live square pack.png preview + info
		graphics.fill(sideX, canvasY, sideX + sideW, canvasY + canvasH, 0xFF141822);
		graphics.outline(sideX, canvasY, sideW, canvasH, 0xFF283244);

		int pvSize = this.previewBoxSize;
		int pvX = sideX + (sideW - pvSize) / 2;
		int pvY = canvasY + 20;
		graphics.centeredText(font, UiText.str("livetranslator.crop.preview", "Preview"),
				sideX + sideW / 2, canvasY + 7, 0xFF7CE8B5);

		graphics.fill(pvX, pvY, pvX + pvSize, pvY + pvSize, 0xFF0D1017);
		if (this.previewTexId != null && this.previewTexture != null && this.previewTexW > 0 && this.previewTexH > 0) {
			drawCheckerboard(graphics, pvX, pvY, pvSize, pvSize);
			double sxToTex = this.previewTexW / (double) srcW;
			double syToTex = this.previewTexH / (double) srcH;
			float pu = (float) (this.cropX * sxToTex);
			float pv = (float) (this.cropY * syToTex);
			int pSrcW = Math.max(1, (int) Math.round(this.cropSide * sxToTex));
			int pSrcH = Math.max(1, (int) Math.round(this.cropSide * syToTex));
			graphics.blit(GuiPipeline.TEXTURED, this.previewTexId,
					pvX, pvY, pu, pv, pvSize, pvSize, pSrcW, pSrcH, this.previewTexW, this.previewTexH);
		}
		graphics.outline(pvX, pvY, pvSize, pvSize, 0xFF4CAF7D);

		int infoY = pvY + pvSize + 8;
		int cropPx = Math.max(1, (int) Math.round(this.cropSide));
		int outPx = Math.min(cropPx, PackIconConverter.MAX_ICON_SIZE);
		if (infoY + 22 <= this.resetBtnY - 3) {
			graphics.centeredText(font, UiText.str("livetranslator.crop.crop_size", "Crop: %sx%s", cropPx, cropPx),
					sideX + sideW / 2, infoY, 0xFFC8D4E3);
			graphics.centeredText(font, UiText.str("livetranslator.crop.output_size", "Output: %sx%s", outPx, outPx),
					sideX + sideW / 2, infoY + 12, 0xFF7CE8B5);
		}

		// Footer bar
		graphics.fill(0, this.height - FOOTER_H, this.width, this.height, 0xFF1B202C);
		graphics.fill(0, this.height - FOOTER_H, this.width, this.height - FOOTER_H + 1, 0xFF314056);
		if (this.errorMessage != null) {
			graphics.text(font, font.plainSubstrByWidth(this.errorMessage, Math.max(60, this.width - 160)),
					10, this.height - FOOTER_H + 11, 0xFFFF8A80);
		}

		super.extractRenderState(graphics);
	}

	private static void drawCornerHandle(GuiGraphicsExtractor graphics, int cx, int cy, boolean active) {
		int half = 3;
		int fill = active ? 0xFFFFFFFF : 0xFF7CE8B5;
		int border = active ? 0xFF7CE8B5 : 0xFF0E1A16;
		graphics.fill(cx - half, cy - half, cx + half + 1, cy + half + 1, fill);
		graphics.outline(cx - half, cy - half, half * 2 + 1, half * 2 + 1, border);
	}

	private static void drawCheckerboard(GuiGraphicsExtractor graphics, int x, int y, int w, int h) {
		if (w <= 0 || h <= 0) {
			return;
		}
		int cell = 12;
		int c1 = 0xFF1A202B;
		int c2 = 0xFF232B39;
		// Draw solid base first, then only alternating cells to cut quad count by >75%
		graphics.fill(x, y, x + w, y + h, c1);
		for (int row = 0, py = 0; py < h; row++, py += cell) {
			int ch = Math.min(cell, h - py);
			int startPx = (row & 1) == 0 ? cell : 0;
			for (int px = startPx; px < w; px += cell * 2) {
				int cw = Math.min(cell, w - px);
				graphics.fill(x + px, y + py, x + px + cw, y + py + ch, c2);
			}
		}
	}
}
