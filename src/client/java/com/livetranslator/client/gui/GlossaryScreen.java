package com.livetranslator.client.gui;

import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.lang.TranslationPackManager;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Screen for viewing, adding, editing, and removing user-pinned canonical glossary terms.
 * Pinned terms are persisted in glossary.json inside the pack folder and always override
 * automatic glossary votes.
 */
public class GlossaryScreen extends Screen {
	private static final int HEADER_H = 28;
	private static final int FOOTER_H = 32;
	private static final int ROW_H = 18;

	private final Screen parent;

	private EditBox sourceBox;
	private EditBox targetBox;
	private Button pinBtn;

	private List<Map.Entry<String, String>> entries = List.of();
	private int scroll = 0;
	private final ScrollbarHelper scrollbar = new ScrollbarHelper();

	private int panelX;
	private int panelW;
	private int listY;
	private int listH;

	private String notice = null;
	private long noticeUntilMs = 0L;

	public GlossaryScreen(Screen parent) {
		super(UiText.text("livetranslator.glossary.title", "Pinned Glossary Terms"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int margin = 12;
		this.panelX = margin;
		this.panelW = Math.max(260, this.width - margin * 2);

		String prevSrc = this.sourceBox != null ? this.sourceBox.getValue() : "";
		String prevDst = this.targetBox != null ? this.targetBox.getValue() : "";

		int formY = HEADER_H + 18;
		int pinW = 74;
		int gap = 6;
		int fieldsAvail = Math.max(120, this.panelW - pinW - gap * 2);
		int srcW = fieldsAvail / 2;
		int dstW = fieldsAvail - srcW;

		this.sourceBox = new EditBox(this.font, panelX, formY, srcW, 18,
				UiText.text("livetranslator.glossary.source_label", "English term"));
		this.sourceBox.setMaxLength(128);
		this.sourceBox.setValue(prevSrc);
		this.sourceBox.setResponder(s -> updatePinButton());
		this.addRenderableWidget(this.sourceBox);

		this.targetBox = new EditBox(this.font, panelX + srcW + gap, formY, dstW, 18,
				UiText.text("livetranslator.glossary.target_label", "Pinned translation"));
		this.targetBox.setMaxLength(128);
		this.targetBox.setValue(prevDst);
		this.targetBox.setResponder(s -> updatePinButton());
		this.addRenderableWidget(this.targetBox);

		this.pinBtn = Button.builder(UiText.text("livetranslator.glossary.pin_term", "Pin Term"), btn -> pinCurrent())
				.bounds(panelX + srcW + gap + dstW + gap, formY - 1, pinW, 20).build();
		this.addRenderableWidget(this.pinBtn);

		this.listY = formY + 34;
		int contentBottom = this.height - FOOTER_H - 6;
		this.listH = Math.max(48, contentBottom - this.listY);

		int btnY = this.height - FOOTER_H + 6;
		this.addRenderableWidget(Button.builder(UiText.text("livetranslator.button.done", "Done"), btn -> onClose())
				.bounds(this.width - 70, btnY, 58, 20).build());

		refreshEntries();
		updatePinButton();
		this.sourceBox.setFocused(true);
		this.setFocused(this.sourceBox);
	}

	@Override
	protected void setInitialFocus() {
		if (this.sourceBox != null) {
			this.sourceBox.setFocused(true);
			this.setFocused(this.sourceBox);
		}
	}

	private void showNotice(String msg) {
		this.notice = msg;
		this.noticeUntilMs = System.currentTimeMillis() + 2200L;
	}

	private void refreshEntries() {
		Map<String, String> pinned = LiveTranslatorClient.packManager.getPinnedTerms();
		this.entries = new ArrayList<>(pinned.entrySet());
		int visibleRows = Math.max(1, this.listH / ROW_H);
		int maxScroll = Math.max(0, this.entries.size() - visibleRows);
		this.scroll = Math.max(0, Math.min(this.scroll, maxScroll));
	}

	private void updatePinButton() {
		if (this.pinBtn == null || this.sourceBox == null || this.targetBox == null) {
			return;
		}
		String src = this.sourceBox.getValue().trim();
		String dst = this.targetBox.getValue().trim();
		this.pinBtn.active = !src.isEmpty() && !dst.isEmpty();
		boolean exists = !src.isEmpty() && LiveTranslatorClient.packManager.getPinnedTerm(src) != null;
		this.pinBtn.setMessage(exists
				? UiText.text("livetranslator.glossary.update", "Update")
				: UiText.text("livetranslator.glossary.pin_term", "Pin Term"));
	}

	private void pinCurrent() {
		if (this.sourceBox == null || this.targetBox == null) {
			return;
		}
		String src = this.sourceBox.getValue().trim();
		String dst = this.targetBox.getValue().trim();
		if (src.isEmpty() || dst.isEmpty()) {
			return;
		}
		TranslationPackManager pack = LiveTranslatorClient.packManager;
		pack.setPinnedTerm(src, dst);
		LiveTranslatorClient.syncPinnedGlossary();
		refreshEntries();
		this.sourceBox.setValue("");
		this.targetBox.setValue("");
		updatePinButton();
		this.sourceBox.setFocused(true);
		this.setFocused(this.sourceBox);
		showNotice(UiText.str("livetranslator.glossary.notice_pinned", "Pinned: %s → %s", src, dst));
	}

	private void removeEntry(String src) {
		if (LiveTranslatorClient.packManager.removePinnedTerm(src)) {
			LiveTranslatorClient.syncPinnedGlossary();
			refreshEntries();
			updatePinButton();
			showNotice(UiText.str("livetranslator.glossary.notice_unpinned", "Unpinned: %s", src));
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
		if (event.key() == InputConstants.KEY_TAB && !event.hasControlDown() && !event.hasAltDown()) {
			if (this.getFocused() == this.sourceBox && this.targetBox != null) {
				this.sourceBox.setFocused(false);
				this.targetBox.setFocused(true);
				this.setFocused(this.targetBox);
				return true;
			} else if (this.getFocused() == this.targetBox && this.sourceBox != null) {
				this.targetBox.setFocused(false);
				this.sourceBox.setFocused(true);
				this.setFocused(this.sourceBox);
				return true;
			}
		}
		if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
			if (this.getFocused() == this.sourceBox && this.targetBox != null && this.targetBox.getValue().trim().isEmpty()) {
				this.sourceBox.setFocused(false);
				this.targetBox.setFocused(true);
				this.setFocused(this.targetBox);
				return true;
			}
			if (this.pinBtn != null && this.pinBtn.active) {
				pinCurrent();
				return true;
			}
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
				if (idx >= 0 && idx < entries.size()) {
					Map.Entry<String, String> entry = entries.get(idx);
					if (mx >= rowRight - 22) {
						removeEntry(entry.getKey());
						return true;
					}
					this.sourceBox.setValue(entry.getKey());
					this.targetBox.setValue(entry.getValue());
					updatePinButton();
					this.targetBox.setFocused(true);
					this.setFocused(this.targetBox);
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
			int maxScroll = Math.max(0, entries.size() - visibleRows);
			int delta = verticalAmount > 0 ? -2 : 2;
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
		String titleText = UiText.str("livetranslator.glossary.title", "Pinned Glossary Terms");
		graphics.text(font, titleText, 12, 10, 0xFF7CE8B5);

		int learnedTerms = LiveTranslatorClient.glossary != null ? LiveTranslatorClient.glossary.getLearnedTermCount() : 0;
		int learnedTemplates = LiveTranslatorClient.glossary != null ? LiveTranslatorClient.glossary.getLearnedTemplateCount() : 0;
		String stats = UiText.str("livetranslator.glossary.stats",
				"%s pinned  ·  %s learned terms  ·  %s templates",
				entries.size(), learnedTerms, learnedTemplates);
		int titleEnd = 12 + font.width(titleText) + 12;
		int availStatsW = this.width - 12 - titleEnd;
		if (availStatsW >= 40) {
			String shownStats = font.plainSubstrByWidth(stats, availStatsW);
			graphics.text(font, shownStats, this.width - font.width(shownStats) - 12, 10, 0xFF9AA6B8);
		}

		// Form labels
		if (sourceBox != null) {
			graphics.text(font, UiText.str("livetranslator.glossary.source_field", "English term:"),
					sourceBox.getX(), sourceBox.getY() - 10, 0xFFC0CAD8);
		}
		if (targetBox != null) {
			graphics.text(font, UiText.str("livetranslator.glossary.target_field", "Pinned translation:"),
					targetBox.getX(), targetBox.getY() - 10, 0xFFC0CAD8);
		}

		// List header / notice
		int subY = listY - 12;
		if (notice != null && System.currentTimeMillis() < noticeUntilMs) {
			graphics.text(font, font.plainSubstrByWidth(notice, panelW), panelX, subY, 0xFF7CE8B5);
		} else {
			String help = UiText.str("livetranslator.glossary.help",
					"Pinned terms always override automatic suggestions");
			graphics.text(font, font.plainSubstrByWidth(help, panelW), panelX, subY, 0xFF8FD3FF);
		}

		// Pinned terms list
		graphics.fill(panelX, listY, panelX + panelW, listY + listH, 0xFF141822);
		graphics.outline(panelX, listY, panelW, listH, 0xFF283244);

		int visibleRows = Math.max(1, listH / ROW_H);
		this.scrollbar.update(panelX + panelW - ScrollbarHelper.DEFAULT_WIDTH - 1, listY + 1,
				ScrollbarHelper.DEFAULT_WIDTH, listH - 2,
				entries.size(), visibleRows, scroll);
		int rowRightX = this.scrollbar.isVisible()
				? (panelX + panelW - ScrollbarHelper.DEFAULT_WIDTH - 3)
				: (panelX + panelW - 1);
		int rowW = Math.max(60, rowRightX - panelX);

		graphics.enableScissor(panelX + 1, listY + 1, rowRightX, listY + listH - 1);
		if (entries.isEmpty()) {
			graphics.centeredText(font, UiText.str("livetranslator.glossary.empty", "No pinned terms yet"),
					panelX + rowW / 2, listY + listH / 2 - 4, 0xFF6B7280);
		} else {
			for (int i = 0; i < visibleRows + 1; i++) {
				int idx = scroll + i;
				if (idx >= entries.size()) {
					break;
				}
				Map.Entry<String, String> entry = entries.get(idx);
				int ry = listY + i * ROW_H;
				boolean hovered = mx >= panelX + 1 && mx < rowRightX
						&& my >= Math.max(listY + 1, ry) && my < Math.min(listY + listH - 1, ry + ROW_H);
				if (hovered) {
					graphics.fill(panelX + 1, ry, rowRightX, ry + ROW_H, 0xFF212B3B);
				} else if (i % 2 == 1) {
					graphics.fill(panelX + 1, ry, rowRightX, ry + ROW_H, 0xFF171C27);
				}

				int usableW = Math.max(40, rowW - 34);
				int leftW = Math.max(40, (usableW - 18) / 2);
				String srcShown = font.plainSubstrByWidth(entry.getKey(), leftW);
				graphics.text(font, srcShown, panelX + 8, ry + 5, 0xFF8FD3FF);

				int arrowX = panelX + 8 + leftW + 4;
				graphics.text(font, "→", arrowX, ry + 5, 0xFF7CE8B5);

				int dstX = arrowX + 12;
				int dstW = Math.max(30, rowRightX - dstX - 24);
				String dstShown = font.plainSubstrByWidth(entry.getValue(), dstW);
				graphics.text(font, dstShown, dstX, ry + 5, 0xFFE8FFF3);

				boolean xHovered = hovered && mx >= rowRightX - 22;
				graphics.text(font, "×", rowRightX - 14, ry + 5, xHovered ? 0xFFFF5252 : 0xFFFF8A80);
			}
		}
		graphics.disableScissor();
		this.scrollbar.render(graphics, mx, my);

		// Footer
		graphics.fill(0, this.height - FOOTER_H, this.width, this.height, 0xFF1B202C);
		graphics.fill(0, this.height - FOOTER_H, this.width, this.height - FOOTER_H + 1, 0xFF314056);

		super.extractRenderState(graphics);
	}
}
