package com.livetranslator.client.gui;

import com.livetranslator.client.lang.PlaceholderChecker;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Compact bar showing color-coded clickable placeholder chips (e.g. %1$s, %2$s) that match
 * the color-coded placeholders in reference text, with a concise hover tooltip.
 */
final class PlaceholderChipBar {
	private record ChipHitbox(int x, int y, int width, int height, PlaceholderChecker.PlaceholderInfo info) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + width && my >= y && my < y + height;
		}
	}

	private final List<ChipHitbox> hitboxes = new ArrayList<>();

	void clear() {
		hitboxes.clear();
	}

	/**
	 * Builds a Component whose placeholders (%s, %1$s, %2$s, etc.) are colored by their 1-based slot index.
	 */
	static Component colorize(String text, int baseColor) {
		if (text == null || text.isEmpty()) {
			return Component.empty();
		}
		List<PlaceholderChecker.Span> spans = PlaceholderChecker.findSpans(text);
		if (spans.isEmpty()) {
			return Component.literal(text).withStyle(Style.EMPTY.withColor(baseColor));
		}
		MutableComponent result = Component.empty();
		Style baseStyle = Style.EMPTY.withColor(baseColor);
		int pos = 0;
		for (PlaceholderChecker.Span span : spans) {
			if (span.start() > pos) {
				result.append(Component.literal(text.substring(pos, span.start())).withStyle(baseStyle));
			}
			int slotColor = PlaceholderChecker.colorForSlot(span.index());
			result.append(Component.literal(text.substring(span.start(), span.end()))
					.withStyle(Style.EMPTY.withColor(slotColor)));
			pos = span.end();
		}
		if (pos < text.length()) {
			result.append(Component.literal(text.substring(pos)).withStyle(baseStyle));
		}
		return result;
	}

	/**
	 * Builds a color-coded Component for a reference row, keeping transliterated and original-script
	 * placeholder numbering independent when both are shown side by side.
	 */
	static Component colorizeReference(String translit, String raw, boolean showBoth, int baseColor) {
		if (!showBoth || raw == null || raw.isEmpty()) {
			return colorize(translit, baseColor);
		}
		MutableComponent combined = Component.empty();
		combined.append(colorize(translit, baseColor));
		combined.append(Component.literal("  [").withStyle(Style.EMPTY.withColor(baseColor)));
		combined.append(colorize(raw, baseColor));
		combined.append(Component.literal("]").withStyle(Style.EMPTY.withColor(baseColor)));
		return combined;
	}

	void render(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY,
				List<PlaceholderChecker.PlaceholderInfo> items) {
		hitboxes.clear();
		if (items == null || items.isEmpty() || width < 60) {
			return;
		}

		int barH = 14;
		graphics.fill(x, y, x + width, y + barH, 0xFF151E2A);
		graphics.outline(x, y, width, barH, 0xFF2D4B63);

		String prefix = UiText.str("livetranslator.placeholder.blanks", "Blanks:");
		graphics.text(font, prefix, x + 5, y + 3, 0xFF9AA6B8);

		int helpW = font.width("?") + 6;
		int helpX = x + width - helpW - 3;
		int maxChipX = helpX - 4;
		int cx = x + 5 + font.width(prefix) + 5;

		PlaceholderChecker.PlaceholderInfo hoveredChip = null;
		for (PlaceholderChecker.PlaceholderInfo info : items) {
			String label = (info.present() ? "✓ " : "+ ") + info.insertToken();
			int cw = font.width(label) + 8;
			if (cx + cw > maxChipX) {
				break;
			}
			boolean hovered = mouseX >= cx && mouseX < cx + cw && mouseY >= y + 1 && mouseY < y + barH - 1;
			if (hovered) {
				hoveredChip = info;
			}
			int slotColor = PlaceholderChecker.colorForSlot(info.index());
			int bg;
			if (info.present()) {
				bg = hovered ? 0xFF234B3A : 0xFF183127;
			} else {
				bg = hovered ? 0xFF28384D : 0xFF1B2433;
			}
			graphics.fill(cx, y + 1, cx + cw, y + barH - 1, bg);
			graphics.outline(cx, y + 1, cw, barH - 2, slotColor);
			graphics.text(font, label, cx + 4, y + 3, slotColor);

			hitboxes.add(new ChipHitbox(cx, y + 1, cw, barH - 2, info));
			cx += cw + 4;
		}

		boolean helpHovered = mouseX >= helpX && mouseX < helpX + helpW && mouseY >= y + 1 && mouseY < y + barH - 1;
		graphics.fill(helpX, y + 1, helpX + helpW, y + barH - 1, helpHovered ? 0xFF2B4B6B : 0xFF1C2838);
		graphics.outline(helpX, y + 1, helpW, barH - 2, helpHovered ? 0xFF8FD3FF : 0xFF3E506B);
		graphics.text(font, "?", helpX + 3, y + 3, helpHovered ? 0xFFFFFFFF : 0xFF8FD3FF);

		boolean barHovered = mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + barH;
		if (barHovered) {
			List<Component> tooltip = new ArrayList<>(2);
			if (hoveredChip != null) {
				int slotColor = PlaceholderChecker.colorForSlot(hoveredChip.index());
				tooltip.add(UiText.text("livetranslator.placeholder.insert_tip",
								"Click to insert %s at cursor", hoveredChip.insertToken())
						.withStyle(Style.EMPTY.withColor(slotColor)));
			} else {
				tooltip.add(UiText.text("livetranslator.placeholder.bar_tip",
								"Click a chip to insert at cursor")
						.withStyle(ChatFormatting.AQUA));
			}
			tooltip.add(UiText.text("livetranslator.placeholder.explain",
							"Minecraft replaces these with live names, items, or numbers in-game.")
					.withStyle(ChatFormatting.GRAY));
			graphics.setComponentTooltipForNextFrame(font, tooltip, mouseX, mouseY);
		}
	}

	boolean handleClick(double mouseX, double mouseY, EditBox targetBox) {
		if (targetBox == null) {
			return false;
		}
		return handleClick(mouseX, mouseY, targetBox::insertText);
	}

	boolean handleClick(double mouseX, double mouseY, Consumer<String> insertAction) {
		if (insertAction == null || hitboxes.isEmpty()) {
			return false;
		}
		for (ChipHitbox box : hitboxes) {
			if (box.contains(mouseX, mouseY)) {
				insertAction.accept(box.info().insertToken());
				return true;
			}
		}
		return false;
	}
}
