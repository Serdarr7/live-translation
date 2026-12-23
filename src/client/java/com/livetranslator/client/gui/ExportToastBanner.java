package com.livetranslator.client.gui;

import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.lang.PackExporter;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Interactive floating toast banner shown after exporting a release ZIP archive.
 * Displays export summary/error details with a clickable "Open Folder" action and dismiss button.
 */
public final class ExportToastBanner {
	private static final long DISPLAY_DURATION_MS = 10_000L;
	private static final int CARD_H = 44;

	private boolean visible = false;
	private boolean error = false;
	private String title = "";
	private String subtitle = "";
	private Path folderToOpen = null;
	private long expiresAtMs = 0L;

	// Hitboxes updated during render
	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int openBtnX;
	private int openBtnY;
	private int openBtnW;
	private int openBtnH;
	private int closeBtnX;
	private int closeBtnY;
	private int closeBtnSize;

	public void showSuccess(PackExporter.ExportResult result) {
		if (result == null) {
			return;
		}
		this.visible = true;
		this.error = false;
		this.title = "✓ " + UiText.str("livetranslator.export.banner.success", "Exported %s",
				result.zipPath().getFileName().toString());
		String nsLabel = result.namespaceCount() == 1
				? UiText.str("livetranslator.export.namespace_one", "1 namespace")
				: UiText.str("livetranslator.export.namespace_many", "%s namespaces", result.namespaceCount());
		String fileLabel = result.fileCount() == 1
				? UiText.str("livetranslator.export.file_one", "1 file")
				: UiText.str("livetranslator.export.file_many", "%s files", result.fileCount());
		this.subtitle = fileLabel + " · " + nsLabel + " · " + formatSize(result.sizeBytes());
		this.folderToOpen = result.zipPath().getParent();
		this.expiresAtMs = System.currentTimeMillis() + DISPLAY_DURATION_MS;
	}

	public void showError(String message) {
		this.visible = true;
		this.error = true;
		this.title = "⚠ " + UiText.str("livetranslator.export.banner.failed", "Export Failed");
		this.subtitle = (message == null || message.isBlank())
				? UiText.str("livetranslator.export.banner.failed_default", "Could not create release ZIP")
				: message;
		this.folderToOpen = null;
		this.expiresAtMs = System.currentTimeMillis() + DISPLAY_DURATION_MS;
	}

	public void dismiss() {
		this.visible = false;
	}

	public boolean isVisible() {
		if (!visible) {
			return false;
		}
		if (System.currentTimeMillis() >= expiresAtMs) {
			visible = false;
			return false;
		}
		return true;
	}

	public void render(GuiGraphicsExtractor graphics, Font font, int rightEdgeX, int topY, int maxWidth, int mx, int my) {
		if (!isVisible()) {
			return;
		}

		boolean hasOpenBtn = !error && folderToOpen != null;
		String openLabel = UiText.str("livetranslator.button.open_folder", "Open Folder");
		int openW = hasOpenBtn ? (font.width(openLabel) + 12) : 0;
		int closeW = 14;
		int neededTextW = Math.max(font.width(title), font.width(subtitle));
		int desiredW = Math.max(210, neededTextW + (hasOpenBtn ? (openW + 14) : 0) + closeW + 20);
		this.cardW = Math.min(Math.max(180, maxWidth), Math.min(360, desiredW));
		this.cardH = CARD_H;
		this.cardX = Math.max(6, rightEdgeX - this.cardW);
		this.cardY = topY;

		// Pause auto-dismiss while the user is hovering the toast so they can click Open Folder calmly
		boolean cardHovered = mx >= cardX && mx < cardX + cardW && my >= cardY && my < cardY + cardH;
		if (cardHovered) {
			this.expiresAtMs = Math.max(this.expiresAtMs, System.currentTimeMillis() + 2500L);
		}

		int bgColor = error ? 0xF5261519 : 0xF512211C;
		int borderColor = error ? 0xFFFF6B6B : 0xFF56D693;
		int accentColor = error ? 0xFFFF6B6B : 0xFF56D693;
		int titleColor = error ? 0xFFFFB4B4 : 0xFF7CE8B5;

		// Drop shadow + card body
		graphics.fill(cardX + 2, cardY + 2, cardX + cardW + 2, cardY + cardH + 2, 0x88000000);
		graphics.fill(cardX, cardY, cardX + cardW, cardY + cardH, bgColor);
		graphics.fill(cardX, cardY, cardX + 3, cardY + cardH, accentColor);
		graphics.outline(cardX, cardY, cardW, cardH, borderColor);

		// Dismiss button (top-right)
		this.closeBtnSize = 12;
		this.closeBtnX = cardX + cardW - closeBtnSize - 4;
		this.closeBtnY = cardY + 4;
		boolean closeHovered = mx >= closeBtnX && mx < closeBtnX + closeBtnSize
				&& my >= closeBtnY && my < closeBtnY + closeBtnSize;
		graphics.text(font, "×", closeBtnX + 3, closeBtnY + 2, closeHovered ? 0xFFFFFFFF : 0xFF8FA0B5);

		// Open Folder button (right side, below close button / vertically centered on right)
		int textRightLimit = closeBtnX - 4;
		if (hasOpenBtn) {
			this.openBtnW = openW;
			this.openBtnH = 16;
			this.openBtnX = cardX + cardW - openBtnW - 6;
			this.openBtnY = cardY + cardH - openBtnH - 6;
			boolean openHovered = mx >= openBtnX && mx < openBtnX + openBtnW
					&& my >= openBtnY && my < openBtnY + openBtnH;
			graphics.fill(openBtnX, openBtnY, openBtnX + openBtnW, openBtnY + openBtnH,
					openHovered ? 0xFF285946 : 0xFF1D4033);
			graphics.outline(openBtnX, openBtnY, openBtnW, openBtnH,
					openHovered ? 0xFF7CE8B5 : 0xFF4CAF7D);
			graphics.centeredText(font, openLabel, openBtnX + openBtnW / 2, openBtnY + 4,
					openHovered ? 0xFFFFFFFF : 0xFFE6FFF2);
		} else {
			this.openBtnW = 0;
			this.openBtnH = 0;
		}

		// Title & subtitle text
		int textX = cardX + 9;
		int titleAvailW = Math.max(40, textRightLimit - textX);
		String shownTitle = font.plainSubstrByWidth(title, titleAvailW);
		graphics.text(font, shownTitle, textX, cardY + 7, titleColor);

		int subRightLimit = hasOpenBtn ? (openBtnX - 8) : (cardX + cardW - 8);
		int subAvailW = Math.max(40, subRightLimit - textX);
		String shownSub = font.plainSubstrByWidth(subtitle, subAvailW);
		graphics.text(font, shownSub, textX, cardY + 21, 0xFFC8D4E3);

		if (hasOpenBtn) {
			String locHint = font.plainSubstrByWidth(
					UiText.str("livetranslator.export.banner.saved_in", "Saved in exports/"), subAvailW);
			graphics.text(font, locHint, textX, cardY + 32, 0xFF7D93A8);
		}
	}

	public boolean mouseClicked(double mx, double my) {
		if (!isVisible()) {
			return false;
		}
		if (mx < cardX || mx >= cardX + cardW || my < cardY || my >= cardY + cardH) {
			return false;
		}
		if (mx >= closeBtnX && mx < closeBtnX + closeBtnSize
				&& my >= closeBtnY && my < closeBtnY + closeBtnSize) {
			dismiss();
			return true;
		}
		if (!error && folderToOpen != null && openBtnW > 0
				&& mx >= openBtnX && mx < openBtnX + openBtnW
				&& my >= openBtnY && my < openBtnY + openBtnH) {
			LiveTranslatorClient.openPackFolder(folderToOpen);
			return true;
		}
		return true; // Consume click inside card so it doesn't click through to elements behind it
	}

	static String formatSize(long bytes) {
		if (bytes < 1024L) {
			return bytes + " B";
		}
		if (bytes < 1024L * 1024L) {
			return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
		}
		return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0));
	}
}
