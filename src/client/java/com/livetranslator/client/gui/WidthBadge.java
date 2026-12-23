package com.livetranslator.client.gui;

import com.livetranslator.client.lang.WidthChecker;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.List;
import java.util.Locale;

/**
 * Renders a compact "Likely to clip" warning pill only when the translation's rendered pixel width
 * significantly exceeds English (en_us) and risks clipping on Minecraft buttons.
 */
final class WidthBadge {
	private WidthBadge() {
	}

	/**
	 * Renders the badge right-aligned at {@code rightX}, returning the badge's total rendered width (or 0 if hidden).
	 */
	static int renderRightAligned(GuiGraphicsExtractor graphics, Font font,
								  int rightX, int y, int maxWidth,
								  int mouseX, int mouseY,
								  WidthChecker.WidthResult result) {
		if (result == null || result.severity() != WidthChecker.Severity.OVERFLOW || maxWidth < 56) {
			return 0;
		}
		String baseLabel = UiText.str("livetranslator.width.likely_to_clip", "Likely to clip");
		String text = "⚠ " + baseLabel;
		int bw = font.width(text) + 6;
		if (bw > maxWidth) {
			text = baseLabel;
			bw = font.width(text) + 6;
			if (bw > maxWidth) {
				return 0;
			}
		}
		int bx = rightX - bw;
		int by = y - 1;
		int bh = 11;

		graphics.fill(bx, by, bx + bw, by + bh, 0xFF3A1A1E);
		graphics.outline(bx, by, bw, bh, 0xFFFF6E6E);
		graphics.text(font, text, bx + 3, by + 2, 0xFFFF8A80);

		if (mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + bh) {
			String ratioStr = String.format(Locale.ROOT, "%.1f", result.ratio());
			Component detail = UiText.text("livetranslator.width.tooltip",
							"%spx vs English %spx (%s×)",
							result.translationWidth(), result.englishWidth(), ratioStr)
					.withStyle(Style.EMPTY.withColor(ChatFormatting.RED));
			graphics.setComponentTooltipForNextFrame(font, List.of(detail), mouseX, mouseY);
		}

		return bw;
	}
}
