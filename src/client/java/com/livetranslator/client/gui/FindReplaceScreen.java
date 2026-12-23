package com.livetranslator.client.gui;

import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.lang.TranslationFindReplace;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Modal batch Find & Replace screen accessible from the Translation Browser.
 * Searches across translated entries (plain text with optional Match Case & Match Accents),
 * previews before -> after diffs with per-entry selection, and applies all
 * changes as a single Undo-able batch.
 */
public class FindReplaceScreen extends Screen {
	private static final int HEADER_H = 28;
	private static final int FOOTER_H = 32;
	private static final int ROW_H = 28;

	private record CachedRowLines(FormattedCharSequence beforeLine, FormattedCharSequence afterLine) {
	}

	private final Screen parent;

	private EditBox findBox;
	private EditBox replaceBox;
	private Button caseBtn;
	private Button accentsBtn;
	private Button selectToggleBtn;
	private Button applyBtn;

	private String lastFind = "";
	private String lastReplace = "";
	private boolean caseSensitive = false;
	private boolean matchDiacritics = false;

	private List<TranslationFindReplace.MatchPreview> previews = List.of();
	private final Set<String> excludedKeys = new HashSet<>();
	private final Map<String, CachedRowLines> rowLineCache = new HashMap<>();
	private int cachedHalfW = -1;
	private int cachedAfterW = -1;
	private int scroll = 0;
	private final ScrollbarHelper scrollbar = new ScrollbarHelper();

	// Layout regions
	private int panelX;
	private int panelW;
	private int listY;
	private int listH;

	public FindReplaceScreen(Screen parent) {
		super(UiText.text("livetranslator.find_replace.title", "Batch Find & Replace"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int margin = 12;
		this.panelX = margin;
		this.panelW = Math.max(260, this.width - margin * 2);

		int formY = HEADER_H + 18;
		int caseW = 64;
		int accentsW = 80;
		int gap = 6;
		int fieldsAvail = Math.max(100, this.panelW - caseW - accentsW - gap * 3);
		int findW = fieldsAvail / 2;
		int replaceW = fieldsAvail - findW;

		String prevFind = (this.findBox != null) ? this.findBox.getValue() : this.lastFind;
		String prevReplace = (this.replaceBox != null) ? this.replaceBox.getValue() : this.lastReplace;

		this.findBox = new EditBox(this.font, panelX, formY, findW, 18,
				UiText.text("livetranslator.find_replace.find_hint", "Find"));
		this.findBox.setMaxLength(256);
		this.findBox.setValue(prevFind);
		this.findBox.setResponder(s -> {
			if (!s.equals(this.lastFind)) {
				this.lastFind = s;
				this.excludedKeys.clear();
				this.scroll = 0;
				recomputePreview();
			}
		});
		this.addRenderableWidget(this.findBox);

		this.replaceBox = new EditBox(this.font, panelX + findW + gap, formY, replaceW, 18,
				UiText.text("livetranslator.find_replace.replace_hint", "Replace"));
		this.replaceBox.setMaxLength(256);
		this.replaceBox.setValue(prevReplace);
		this.replaceBox.setResponder(s -> {
			if (!s.equals(this.lastReplace)) {
				this.lastReplace = s;
				recomputePreview();
			}
		});
		this.addRenderableWidget(this.replaceBox);

		int caseX = panelX + findW + gap + replaceW + gap;
		this.caseBtn = Button.builder(caseLabel(), btn -> {
			this.caseSensitive = !this.caseSensitive;
			btn.setMessage(caseLabel());
			this.excludedKeys.clear();
			this.scroll = 0;
			recomputePreview();
		}).bounds(caseX, formY - 1, caseW, 20).build();
		this.addRenderableWidget(this.caseBtn);

		int accentsX = caseX + caseW + gap;
		this.accentsBtn = Button.builder(accentsLabel(), btn -> {
			this.matchDiacritics = !this.matchDiacritics;
			btn.setMessage(accentsLabel());
			this.excludedKeys.clear();
			this.scroll = 0;
			recomputePreview();
		}).bounds(accentsX, formY - 1, accentsW, 20).build();
		this.addRenderableWidget(this.accentsBtn);

		this.listY = formY + 36;
		int contentBottom = this.height - FOOTER_H - 6;
		this.listH = Math.max(48, contentBottom - this.listY);

		int btnY = this.height - FOOTER_H + 6;
		this.selectToggleBtn = Button.builder(
						UiText.text("livetranslator.find_replace.select_none", "Select None"), btn -> toggleSelectAllNone())
				.bounds(panelX, btnY, 82, 20).build();
		this.addRenderableWidget(this.selectToggleBtn);

		this.applyBtn = Button.builder(
						UiText.text("livetranslator.find_replace.apply_all", "Apply All"), btn -> applyChanges())
				.bounds(this.width - 178, btnY, 102, 20).build();
		this.addRenderableWidget(this.applyBtn);

		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.cancel", "Cancel"), btn -> onClose())
				.bounds(this.width - 70, btnY, 58, 20).build());

		recomputePreview();
		this.findBox.setFocused(true);
		this.setFocused(this.findBox);
	}

	@Override
	protected void setInitialFocus() {
		if (this.findBox != null) {
			this.findBox.setFocused(true);
			this.setFocused(this.findBox);
		}
	}

	private Component caseLabel() {
		return caseSensitive
				? UiText.text("livetranslator.find_replace.case_on", "Case: ON")
				: UiText.text("livetranslator.find_replace.case_off", "Case: OFF");
	}

	private Component accentsLabel() {
		return matchDiacritics
				? UiText.text("livetranslator.accents.on", "Accents: ON")
				: UiText.text("livetranslator.accents.off", "Accents: OFF");
	}

	private void recomputePreview() {
		this.previews = TranslationFindReplace.preview(
				LiveTranslatorClient.packManager.all(),
				this.lastFind,
				this.lastReplace,
				this.caseSensitive,
				this.matchDiacritics
		);
		this.rowLineCache.clear();
		int visibleRows = Math.max(1, this.listH / ROW_H);
		int maxScroll = Math.max(0, this.previews.size() - visibleRows);
		this.scroll = Math.max(0, Math.min(this.scroll, maxScroll));
		updateApplyButton();
	}

	private int countChangeablePreviews() {
		int count = 0;
		for (TranslationFindReplace.MatchPreview item : this.previews) {
			if (item.hasChange()) {
				count++;
			}
		}
		return count;
	}

	private void toggleSelectAllNone() {
		int changeable = countChangeablePreviews();
		if (changeable == 0) {
			return;
		}
		int selected = countSelectedChanges();
		if (selected > 0) {
			for (TranslationFindReplace.MatchPreview item : this.previews) {
				if (item.hasChange()) {
					this.excludedKeys.add(item.key());
				}
			}
		} else {
			this.excludedKeys.clear();
		}
		this.rowLineCache.clear();
		updateApplyButton();
	}

	private int countSelectedChanges() {
		int count = 0;
		for (TranslationFindReplace.MatchPreview item : this.previews) {
			if (item.hasChange() && !excludedKeys.contains(item.key())) {
				count++;
			}
		}
		return count;
	}

	private int countTotalOccurrences() {
		int total = 0;
		for (TranslationFindReplace.MatchPreview item : this.previews) {
			if (item.hasChange() && !excludedKeys.contains(item.key())) {
				total += item.occurrences();
			}
		}
		return total;
	}

	private void updateApplyButton() {
		int changeable = countChangeablePreviews();
		int selected = countSelectedChanges();
		if (this.selectToggleBtn != null) {
			this.selectToggleBtn.active = changeable > 0;
			this.selectToggleBtn.setMessage(selected > 0
					? UiText.text("livetranslator.find_replace.select_none", "Select None")
					: UiText.text("livetranslator.find_replace.select_all", "Select All"));
		}
		if (this.applyBtn == null) {
			return;
		}
		this.applyBtn.active = selected > 0;
		if (selected == 0) {
			this.applyBtn.setMessage(UiText.text("livetranslator.find_replace.apply_all", "Apply All"));
		} else if (selected == changeable) {
			this.applyBtn.setMessage(UiText.text("livetranslator.find_replace.apply_all_count", "Apply All (%s)", selected));
		} else {
			this.applyBtn.setMessage(UiText.text("livetranslator.find_replace.apply_count", "Apply (%s)", selected));
		}
	}

	private void applyChanges() {
		List<TranslationFindReplace.MatchPreview> selected = new ArrayList<>();
		for (TranslationFindReplace.MatchPreview item : this.previews) {
			if (item.hasChange() && !excludedKeys.contains(item.key())) {
				selected.add(item);
			}
		}
		if (selected.isEmpty()) {
			return;
		}
		int applied = TranslationFindReplace.apply(
				selected,
				LiveTranslatorClient.packManager,
				LiveTranslatorClient.undoManager,
				this.lastFind,
				this.lastReplace
		);
		if (applied > 0) {
			LiveTranslatorClient.rebuildGlossary();
			if (this.parent instanceof TranslationBrowserScreen browser) {
				String noticeMsg = applied == 1
						? UiText.str("livetranslator.find_replace.applied_one", "Replaced in 1 key (Ctrl+Z to undo)")
						: UiText.str("livetranslator.find_replace.applied_many", "Replaced in %s keys (Ctrl+Z to undo)", applied);
				browser.onExternalPackModified(noticeMsg);
			}
		}
		onClose();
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
		if (event.key() == InputConstants.KEY_TAB && !event.hasControlDown() && !event.hasAltDown()) {
			if (this.getFocused() == this.findBox && this.replaceBox != null) {
				this.findBox.setFocused(false);
				this.replaceBox.setFocused(true);
				this.setFocused(this.replaceBox);
				return true;
			} else if (this.getFocused() == this.replaceBox && this.findBox != null) {
				this.replaceBox.setFocused(false);
				this.findBox.setFocused(true);
				this.setFocused(this.findBox);
				return true;
			}
		}
		if ((event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)
				&& event.hasControlDown() && this.applyBtn != null && this.applyBtn.active) {
			applyChanges();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.isLeftMouse()) {
			double mx = event.x();
			double my = event.y();

			int newScroll = this.scrollbar.mouseClicked(mx, my);
			if (newScroll >= 0) {
				this.scroll = newScroll;
				return true;
			}

			int rowRight = this.scrollbar.isVisible() ? (this.scrollbar.getTrackX() - 2) : (panelX + panelW);
			if (mx >= panelX && mx < rowRight && my >= listY && my < listY + listH) {
				int idx = scroll + (int) ((my - listY) / ROW_H);
				if (idx >= 0 && idx < previews.size()) {
					TranslationFindReplace.MatchPreview clicked = previews.get(idx);
					if (clicked.hasChange()) {
						String key = clicked.key();
						if (!excludedKeys.remove(key)) {
							excludedKeys.add(key);
						}
						this.rowLineCache.remove(key);
						updateApplyButton();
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
			int newScroll = this.scrollbar.mouseDragged(event.y());
			if (newScroll >= 0) {
				this.scroll = newScroll;
				return true;
			}
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (this.scrollbar.mouseReleased()) {
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (mouseX >= panelX && mouseX < panelX + panelW && mouseY >= listY && mouseY < listY + listH) {
			int visibleRows = Math.max(1, listH / ROW_H);
			int maxScroll = Math.max(0, previews.size() - visibleRows);
			int delta = verticalAmount > 0 ? -3 : 3;
			scroll = Math.max(0, Math.min(scroll + delta, maxScroll));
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
		graphics.text(font, UiText.str("livetranslator.find_replace.title", "Batch Find & Replace"), 12, 10, 0xFF7CE8B5);
		String packLabel = LiveTranslatorClient.packManager.getDisplayLabel();
		graphics.text(font, packLabel, this.width - font.width(packLabel) - 12, 10, 0xFF9AA6B8);

		// Field labels
		if (findBox != null) {
			graphics.text(font, UiText.str("livetranslator.find_replace.find_label", "Find:"),
					findBox.getX(), findBox.getY() - 10, 0xFFC0CAD8);
		}
		if (replaceBox != null) {
			graphics.text(font, UiText.str("livetranslator.find_replace.replace_label", "Replace with:"),
					replaceBox.getX(), replaceBox.getY() - 10, 0xFFC0CAD8);
		}

		// Summary bar
		int summaryY = listY - 12;
		String summary;
		int summaryColor;
		if (lastFind.isEmpty()) {
			int translatedTotal = LiveTranslatorClient.packManager.size();
			summary = translatedTotal == 1
					? UiText.str("livetranslator.find_replace.entry_one", "1 entry")
					: UiText.str("livetranslator.find_replace.entry_many", "%s entries", translatedTotal);
			summaryColor = 0xFF8FD3FF;
		} else if (previews.isEmpty()) {
			summary = UiText.str("livetranslator.find_replace.no_matches", "No matching entries");
			summaryColor = 0xFFFFB74D;
		} else {
			int selected = countSelectedChanges();
			int occ = countTotalOccurrences();
			String matchedPart = previews.size() == 1
					? UiText.str("livetranslator.find_replace.matched_one", "1 key matched")
					: UiText.str("livetranslator.find_replace.matched_many", "%s keys matched", previews.size());
			String occPart = occ == 1
					? UiText.str("livetranslator.find_replace.occ_one", "1 match")
					: UiText.str("livetranslator.find_replace.occ_many", "%s matches", occ);
			summary = UiText.str("livetranslator.find_replace.summary",
					"%s · %s selected (%s) — click row to toggle", matchedPart, selected, occPart);
			summaryColor = selected > 0 ? 0xFF7CE8B5 : 0xFFFFB74D;
		}
		graphics.text(font, font.plainSubstrByWidth(summary, panelW), panelX, summaryY, summaryColor);

		// Preview list box
		graphics.fill(panelX, listY, panelX + panelW, listY + listH, 0xFF141822);
		graphics.outline(panelX, listY, panelW, listH, 0xFF283244);

		int visibleRows = Math.max(1, listH / ROW_H);
		this.scrollbar.update(panelX + panelW - ScrollbarHelper.DEFAULT_WIDTH - 1, listY + 1,
				ScrollbarHelper.DEFAULT_WIDTH, listH - 2,
				previews.size(), visibleRows, scroll);
		int rowRightX = this.scrollbar.isVisible()
				? (panelX + panelW - ScrollbarHelper.DEFAULT_WIDTH - 3)
				: (panelX + panelW - 1);
		int rowW = Math.max(60, rowRightX - panelX);

		TranslationFindReplace.MatchPreview hoveredItem = null;

		graphics.enableScissor(panelX + 1, listY + 1, rowRightX, listY + listH - 1);
		if (previews.isEmpty()) {
			String emptyMsg = lastFind.isEmpty()
					? UiText.str("livetranslator.find_replace.prompt", "Enter text above to preview replacements")
					: UiText.str("livetranslator.find_replace.not_found", "No translated entries contain \"%s\"", lastFind);
			graphics.centeredText(font, font.plainSubstrByWidth(emptyMsg, rowW - 16),
					panelX + rowW / 2, listY + listH / 2 - 4, 0xFF6B7280);
		} else {
			for (int i = 0; i < visibleRows + 1; i++) {
				int idx = scroll + i;
				if (idx >= previews.size()) {
					break;
				}
				TranslationFindReplace.MatchPreview item = previews.get(idx);
				int ry = listY + i * ROW_H;
				boolean included = !excludedKeys.contains(item.key()) && item.hasChange();
				boolean hovered = mx >= panelX + 1 && mx < rowRightX && my >= Math.max(listY + 1, ry)
						&& my < Math.min(listY + listH - 1, ry + ROW_H);
				if (hovered) {
					hoveredItem = item;
				}

				int bg;
				if (hovered) {
					bg = 0xFF212B3B;
				} else if (i % 2 == 1) {
					bg = 0xFF171C27;
				} else {
					bg = 0xFF141822;
				}
				graphics.fill(panelX + 1, ry, rowRightX, ry + ROW_H, bg);
				if (included) {
					graphics.fill(panelX + 1, ry, panelX + 3, ry + ROW_H, 0xFF56D693);
				}

				// Row line 1: [✓] key + occurrence count
				String mark = included ? "[✓] " : "[ ] ";
				int markColor = included ? 0xFF7CE8B5 : 0xFF6B7280;
				graphics.text(font, mark, panelX + 6, ry + 4, markColor);
				int keyX = panelX + 6 + font.width(mark);

				String occTag = item.occurrences() > 1 ? ("×" + item.occurrences()) : "";
				if (!item.hasChange()) {
					occTag = UiText.str("livetranslator.find_replace.no_change", "(no change)");
				}
				int occW = occTag.isEmpty() ? 0 : font.width(occTag) + 8;
				String keyShown = font.plainSubstrByWidth(item.key(), Math.max(40, rowRightX - keyX - occW - 6));
				graphics.text(font, keyShown, keyX, ry + 4, included ? 0xFF8FD3FF : 0xFF6E7B8F);
				if (!occTag.isEmpty()) {
					graphics.text(font, occTag, rowRightX - font.width(occTag) - 6, ry + 4,
							item.hasChange() ? 0xFFFFD54F : 0xFF6B7280);
				}

				// Row line 2: before -> after diff (cached per key & column widths)
				int diffY = ry + 15;
				int diffAvail = Math.max(60, rowRightX - keyX - 8);
				int halfW = Math.max(30, (diffAvail - 18) / 2);
				int arrowX = keyX + halfW + 4;
				int afterX = arrowX + 12;
				int afterW = Math.max(30, rowRightX - afterX - 6);

				if (halfW != this.cachedHalfW || afterW != this.cachedAfterW) {
					this.rowLineCache.clear();
					this.cachedHalfW = halfW;
					this.cachedAfterW = afterW;
				}

				CachedRowLines cached = this.rowLineCache.get(item.key());
				if (cached == null) {
					Component beforeComp = buildHighlightedText(item.before(), item.beforeSpans(),
							included ? 0xFFC0CAD8 : 0xFF6B7280,
							included ? 0xFFFF8A80 : 0xFF8B6B6B);
					Component afterComp = item.after().isBlank()
							? UiText.text("livetranslator.find_replace.cleared", "(cleared)")
									.withStyle(Style.EMPTY.withColor(0xFFFFB74D))
							: buildHighlightedText(item.after(), item.afterSpans(),
							included ? 0xFFE8FFF3 : 0xFF6B7280,
							included ? 0xFF56D693 : 0xFF6B8B7B);
					List<FormattedCharSequence> bLines = font.split(beforeComp, halfW);
					List<FormattedCharSequence> aLines = font.split(afterComp, afterW);
					cached = new CachedRowLines(
							bLines.isEmpty() ? null : bLines.getFirst(),
							aLines.isEmpty() ? null : aLines.getFirst()
					);
					this.rowLineCache.put(item.key(), cached);
				}

				if (cached.beforeLine() != null) {
					graphics.text(font, cached.beforeLine(), keyX, diffY, 0xFFC0CAD8);
				}
				graphics.text(font, "→", arrowX, diffY, 0xFF7CE8B5);
				if (cached.afterLine() != null) {
					graphics.text(font, cached.afterLine(), afterX, diffY, 0xFFE8FFF3);
				}
			}
		}
		graphics.disableScissor();
		this.scrollbar.render(graphics, mx, my);

		// Tooltips for Accents button or hovered preview row
		if (accentsBtn != null && accentsBtn.isHovered()) {
			List<Component> tip = List.of(
					(matchDiacritics
							? UiText.text("livetranslator.accents.tip_on_title", "Match Accents: ON")
							: UiText.text("livetranslator.accents.tip_off_title", "Match Accents: OFF"))
							.withStyle(ChatFormatting.AQUA),
					(matchDiacritics
							? UiText.text("livetranslator.accents.tip_on_desc",
									"Exact diacritics required (e ≠ ê, s ≠ ş, i ≠ ı)")
							: UiText.text("livetranslator.accents.tip_off_desc",
									"Ignores accents/diacritics (e matches ê/é, s matches ş, i matches ı)"))
							.withStyle(ChatFormatting.GRAY)
			);
			graphics.setComponentTooltipForNextFrame(font, tip, mx, my);
		} else if (hoveredItem != null) {
			List<Component> tip = List.of(
					Component.literal(hoveredItem.key()).withStyle(ChatFormatting.AQUA),
					UiText.text("livetranslator.find_replace.before", "Before: ").withStyle(ChatFormatting.GRAY)
							.append(buildHighlightedText(hoveredItem.before(), hoveredItem.beforeSpans(), 0xFFD1D9E6, 0xFFFF8A80)),
					UiText.text("livetranslator.find_replace.after", "After:  ").withStyle(ChatFormatting.GRAY)
							.append(hoveredItem.after().isBlank()
									? UiText.text("livetranslator.find_replace.cleared", "(cleared)").withStyle(ChatFormatting.GOLD)
									: buildHighlightedText(hoveredItem.after(), hoveredItem.afterSpans(), 0xFFE8FFF3, 0xFF56D693))
			);
			graphics.setComponentTooltipForNextFrame(font, tip, mx, my);
		}

		// Footer
		graphics.fill(0, this.height - FOOTER_H, this.width, this.height, 0xFF1B202C);
		graphics.fill(0, this.height - FOOTER_H, this.width, this.height - FOOTER_H + 1, 0xFF314056);

		super.extractRenderState(graphics);
	}

	private static Component buildHighlightedText(String raw, List<TranslationFindReplace.Span> spans,
												  int baseColor, int highlightColor) {
		if (spans == null || spans.isEmpty()) {
			return Component.literal(raw.replace("\n", " ↵ ")).withStyle(Style.EMPTY.withColor(baseColor));
		}
		MutableComponent out = Component.empty();
		Style base = Style.EMPTY.withColor(baseColor);
		Style hl = Style.EMPTY.withColor(highlightColor).withUnderlined(true);
		int pos = 0;
		for (TranslationFindReplace.Span span : spans) {
			int s = Math.max(pos, Math.min(span.start(), raw.length()));
			int e = Math.max(s, Math.min(span.end(), raw.length()));
			if (s > pos) {
				out.append(Component.literal(raw.substring(pos, s).replace("\n", " ↵ ")).withStyle(base));
			}
			if (e > s) {
				out.append(Component.literal(raw.substring(s, e).replace("\n", " ↵ ")).withStyle(hl));
			}
			pos = e;
		}
		if (pos < raw.length()) {
			out.append(Component.literal(raw.substring(pos).replace("\n", " ↵ ")).withStyle(base));
		}
		return out;
	}
}
