package com.livetranslator.client.gui;

import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.lang.ReferenceLanguageManager;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Reusable wrapped, scrollable reference language panel with click-to-copy,
 * hover highlight/copy feedback, and a draggable scrollbar.
 */
final class ReferencePanel {
	private static final int ROW_GAP = 2;
	private static final int SCROLL_STEP_PX = 18;
	private static final long COPIED_FLASH_MS = 900L;

	private record RowHitbox(
			int x,
			int topY,
			int bottomY,
			int width,
			int labelW,
			ReferenceLanguageManager.RefLang ref,
			String rawText,
			boolean copyable
	) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + width && my >= topY && my < bottomY;
		}

		boolean labelContains(double mx, double my) {
			return mx >= x && mx < x + labelW && my >= topY && my < bottomY;
		}
	}

	private final List<RowHitbox> hitboxes = new ArrayList<>();
	private final ScrollbarHelper scrollbar = new ScrollbarHelper();

	private int viewX;
	private int viewY;
	private int viewW;
	private int viewH;
	private int scrollY = 0;
	private int maxScrollY = 0;
	private String lastKey = null;

	private String lastCopiedCode = null;
	private long copiedUntilMs = 0L;

	// Cached wrapped & colorized rows to avoid re-splitting every frame
	private String cachedKey = null;
	private int cachedWidth = -1;
	private int cachedHeight = -1;
	private boolean cachedShowOriginalScript = false;
	private List<ReferenceLanguageManager.RefLang> cachedActiveRefs = null;
	private Font cachedFont = null;
	private List<PreparedRow> cachedRows = List.of();
	private int cachedContentW = 0;
	private int cachedTotalH = 0;
	private boolean cachedNeedsScroll = false;

	void resetScroll() {
		this.scrollY = 0;
		this.maxScrollY = 0;
		this.scrollbar.mouseReleased();
	}

	void clear() {
		this.hitboxes.clear();
		this.maxScrollY = 0;
		this.cachedKey = null;
		this.cachedRows = List.of();
		this.cachedTotalH = 0;
		this.cachedNeedsScroll = false;
	}

	boolean isDraggingScrollbar() {
		return scrollbar.isDragging();
	}

	void render(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int height,
				int mouseX, int mouseY, int screenWidth, String key, ReferenceLanguageManager refs) {
		this.viewX = x;
		this.viewY = y;
		this.viewW = width;
		this.viewH = Math.max(0, height);
		this.hitboxes.clear();

		if (key == null || refs == null || height < 12 || width < 40) {
			this.maxScrollY = 0;
			return;
		}
		if (!key.equals(this.lastKey)) {
			this.lastKey = key;
			this.scrollY = 0;
			this.lastCopiedCode = null;
			this.copiedUntilMs = 0L;
		}

		List<ReferenceLanguageManager.RefLang> activeRefs = refs.getActiveLanguages();
		if (activeRefs.isEmpty()) {
			this.maxScrollY = 0;
			return;
		}

		boolean showOriginalScript = LiveTranslatorClient.isShowOriginalScript();

		// Rebuild wrapped/colorized rows only when key, layout size, script mode, font, or active refs change
		if (!key.equals(this.cachedKey)
				|| width != this.cachedWidth
				|| height != this.cachedHeight
				|| showOriginalScript != this.cachedShowOriginalScript
				|| activeRefs != this.cachedActiveRefs
				|| font != this.cachedFont) {
			int measuredW = width;
			List<PreparedRow> measuredRows = prepareRows(font, activeRefs, refs, key, measuredW, showOriginalScript);
			int measuredH = computeTotalHeight(measuredRows);
			boolean needsSb = measuredH > height;
			if (needsSb) {
				measuredW = Math.max(40, width - ScrollbarHelper.DEFAULT_WIDTH - 3);
				measuredRows = prepareRows(font, activeRefs, refs, key, measuredW, showOriginalScript);
				measuredH = computeTotalHeight(measuredRows);
			}
			this.cachedKey = key;
			this.cachedWidth = width;
			this.cachedHeight = height;
			this.cachedShowOriginalScript = showOriginalScript;
			this.cachedActiveRefs = activeRefs;
			this.cachedFont = font;
			this.cachedContentW = measuredW;
			this.cachedRows = measuredRows;
			this.cachedTotalH = measuredH;
			this.cachedNeedsScroll = needsSb;
		}

		int contentW = this.cachedContentW;
		List<PreparedRow> rows = this.cachedRows;
		int totalH = this.cachedTotalH;
		boolean needsScroll = this.cachedNeedsScroll;

		this.maxScrollY = Math.max(0, totalH - height);
		this.scrollY = Math.max(0, Math.min(this.scrollY, this.maxScrollY));

		int sbX = x + width - ScrollbarHelper.DEFAULT_WIDTH;
		this.scrollbar.update(sbX, y, ScrollbarHelper.DEFAULT_WIDTH, height, totalH, height, this.scrollY);

		boolean mouseInViewport = mouseX >= x && mouseX < x + contentW && mouseY >= y && mouseY < y + height;
		long now = System.currentTimeMillis();
		RowHitbox hoveredRow = null;

		graphics.enableScissor(x, y, x + contentW, y + height);
		int curY = y - this.scrollY;
		for (int i = 0; i < rows.size(); i++) {
			PreparedRow row = rows.get(i);
			int rowTop = curY;
			int rowBottom = curY + row.rowH;
			curY = rowBottom + ROW_GAP;

			if (rowBottom <= y || rowTop >= y + height) {
				continue;
			}

			int clipTop = Math.max(y, rowTop);
			int clipBottom = Math.min(y + height, rowBottom);
			RowHitbox hitbox = new RowHitbox(x, clipTop, clipBottom, contentW, row.labelW,
					row.ref, row.raw, row.copyable);
			this.hitboxes.add(hitbox);

			boolean hovered = mouseInViewport && !scrollbar.isDragging() && hitbox.contains(mouseX, mouseY);
			if (hovered) {
				hoveredRow = hitbox;
			}

			boolean recentlyCopied = row.copyable
					&& row.ref.code().equals(this.lastCopiedCode)
					&& now < this.copiedUntilMs;

			int rowBg;
			if (recentlyCopied) {
				rowBg = 0xFF1A3A2E;
			} else if (hovered && row.copyable) {
				rowBg = 0xFF233042;
			} else {
				rowBg = (i % 2 == 0) ? 0xFF1B202C : 0xFF181C26;
			}

			graphics.fill(x, rowTop, x + contentW, rowBottom, rowBg);
			graphics.fill(x, rowTop, x + 3, rowBottom, recentlyCopied ? 0xFF7CE8B5 : row.ref.color());
			if (hovered && row.copyable) {
				graphics.outline(x, rowTop, contentW, row.rowH, 0xFF4B6D8A);
			}
			graphics.text(font, row.ref.shortLabel(), x + 6, rowTop + 3, row.ref.color());

			int textColor = row.raw.isEmpty() ? 0xFF6B7280 : 0xFFE6ECF5;
			for (int li = 0; li < row.lines.size(); li++) {
				int lineY = rowTop + 3 + li * (font.lineHeight + 1);
				if (lineY + font.lineHeight >= y && lineY <= y + height) {
					graphics.text(font, row.lines.get(li), x + row.labelW, lineY, textColor);
				}
			}

			if (recentlyCopied) {
				String badge = "✓ " + UiText.str("livetranslator.ref.copied", "Copied");
				int bw = font.width(badge) + 6;
				int bx = x + contentW - bw - 3;
				int by = Math.max(y + 1, rowTop + 2);
				graphics.fill(bx, by, bx + bw, by + 11, 0xE615382B);
				graphics.outline(bx, by, bw, 11, 0xFF56D693);
				graphics.text(font, badge, bx + 3, by + 2, 0xFF7CE8B5);
			} else if (hovered && row.copyable) {
				String badge = UiText.str("livetranslator.ref.copy", "Copy");
				int bw = font.width(badge) + 6;
				int bx = x + contentW - bw - 3;
				int by = Math.max(y + 1, rowTop + 2);
				graphics.fill(bx, by, bx + bw, by + 11, 0xE61A2636);
				graphics.outline(bx, by, bw, 11, 0xFF5B82A6);
				graphics.text(font, badge, bx + 3, by + 2, 0xFF8FD3FF);
			}
		}
		graphics.disableScissor();

		if (needsScroll) {
			this.scrollbar.render(graphics, mouseX, mouseY);
		}

		// Show only a minimal language-name tooltip when hovering the left short-code badge (never blocking the text)
		if (hoveredRow != null && hoveredRow.labelContains(mouseX, mouseY)) {
			Component labelTip = Component.literal(hoveredRow.ref.displayName() + " (" + hoveredRow.ref.code() + ")")
					.withStyle(Style.EMPTY.withColor(hoveredRow.ref.color()));
			graphics.setTooltipForNextFrame(font, labelTip, mouseX, mouseY);
		}
	}

	boolean mouseClicked(double mouseX, double mouseY, Consumer<String> onCopy) {
		int sbScroll = this.scrollbar.mouseClicked(mouseX, mouseY);
		if (sbScroll >= 0) {
			this.scrollY = sbScroll;
			return true;
		}
		if (mouseX < viewX || mouseX >= viewX + viewW || mouseY < viewY || mouseY >= viewY + viewH) {
			return false;
		}
		for (RowHitbox box : this.hitboxes) {
			if (box.copyable && box.contains(mouseX, mouseY)) {
				this.lastCopiedCode = box.ref.code();
				this.copiedUntilMs = System.currentTimeMillis() + COPIED_FLASH_MS;
				if (onCopy != null) {
					onCopy.accept(box.rawText);
				}
				return true;
			}
		}
		return false;
	}

	boolean mouseDragged(double mouseY) {
		int sbScroll = this.scrollbar.mouseDragged(mouseY);
		if (sbScroll >= 0) {
			this.scrollY = sbScroll;
			return true;
		}
		return false;
	}

	boolean mouseReleased() {
		return this.scrollbar.mouseReleased();
	}

	boolean mouseScrolled(double mouseX, double mouseY, double verticalAmount) {
		if (this.maxScrollY <= 0) {
			return false;
		}
		if (mouseX >= viewX && mouseX < viewX + viewW && mouseY >= viewY && mouseY < viewY + viewH) {
			int delta = verticalAmount > 0 ? -SCROLL_STEP_PX : SCROLL_STEP_PX;
			this.scrollY = Math.max(0, Math.min(this.scrollY + delta, this.maxScrollY));
			return true;
		}
		return false;
	}

	private record PreparedRow(
			ReferenceLanguageManager.RefLang ref,
			String raw,
			String translit,
			boolean copyable,
			boolean showBoth,
			int labelW,
			List<FormattedCharSequence> lines,
			int rowH
	) {
	}

	private static List<PreparedRow> prepareRows(Font font, List<ReferenceLanguageManager.RefLang> activeRefs,
												 ReferenceLanguageManager refs, String key,
												 int contentW, boolean showOriginalScript) {
		List<PreparedRow> out = new ArrayList<>(activeRefs.size());
		for (ReferenceLanguageManager.RefLang ref : activeRefs) {
			String raw = refs.getRaw(ref.code(), key);
			String translit = refs.getTransliterated(ref.code(), key);
			boolean copyable = !raw.isEmpty();
			boolean showBoth = ref.transliterated() && showOriginalScript;
			Component shownComp;
			if (!copyable) {
				String missing = refs.isLanguageAvailable(ref.code())
						? "—"
						: UiText.str("livetranslator.ref.not_loaded", "(not loaded)");
				shownComp = Component.literal(missing);
			} else {
				shownComp = PlaceholderChipBar.colorizeReference(translit, raw, showBoth, 0xFFE6ECF5);
			}
			int labelW = Math.max(33, font.width(ref.shortLabel()) + 10);
			int textW = Math.max(40, contentW - labelW - 6);
			List<FormattedCharSequence> lines = font.split(shownComp, textW);
			int lineCount = Math.max(1, lines.size());
			int rowH = Math.max(15, lineCount * (font.lineHeight + 1) + 4);
			out.add(new PreparedRow(ref, raw, translit, copyable, showBoth, labelW, lines, rowH));
		}
		return out;
	}

	private static int computeTotalHeight(List<PreparedRow> rows) {
		int total = 0;
		for (int i = 0; i < rows.size(); i++) {
			total += rows.get(i).rowH;
			if (i + 1 < rows.size()) {
				total += ROW_GAP;
			}
		}
		return total;
	}
}
