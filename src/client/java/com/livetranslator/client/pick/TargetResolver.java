package com.livetranslator.client.pick;

import com.livetranslator.client.mixin.AbstractContainerScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Resolves translatable keys under the mouse cursor (slots, widgets, rendered text)
 * or under the crosshair in the world (blocks, entities).
 */
public final class TargetResolver {
	public record PickResult(List<String> keys, int x, int y, int width, int height) {
		public String primaryKey() {
			return keys.getFirst();
		}

		public boolean hasBounds() {
			return width > 0 && height > 0;
		}
	}

	private TargetResolver() {
	}

	public static PickResult resolveOnScreen(Minecraft client, Screen screen, double mouseX, double mouseY) {
		if (screen == null) {
			return null;
		}

		if (screen instanceof AbstractContainerScreen<?> containerScreen) {
			SlotWidget slotWidget = ((AbstractContainerScreenAccessor) containerScreen).livetranslator$getHoveredSlot();
			if (slotWidget != null && slotWidget.slot() != null && slotWidget.slot().hasItem()) {
				ItemStack stack = slotWidget.slot().getItem();
				if (!stack.isEmpty()) {
					Set<String> keys = new LinkedHashSet<>();
					keys.addAll(ScreenTextTracker.extractAllKeys(stack.getItemName()));
					keys.addAll(ScreenTextTracker.extractAllKeys(stack.getHoverName()));
					try {
						for (Component line : Screen.getTooltipFromItem(client, stack)) {
							keys.addAll(ScreenTextTracker.extractAllKeys(line));
						}
					} catch (Exception ignored) {
					}
					if (!keys.isEmpty()) {
						return new PickResult(
								ScreenTextTracker.prioritizeKeys(keys),
								slotWidget.getX(),
								slotWidget.getY(),
								slotWidget.getWidth(),
								slotWidget.getHeight()
						);
					}
				}
			}
		}

		ScreenTextTracker.Region textRegion = ScreenTextTracker.findAt(mouseX, mouseY);
		if (textRegion != null && !textRegion.keys().isEmpty()) {
			return new PickResult(
					textRegion.keys(),
					textRegion.x(),
					textRegion.y(),
					textRegion.width(),
					textRegion.height()
			);
		}

		AbstractWidget widget = findWidgetAt(screen, mouseX, mouseY);
		if (widget != null) {
			List<String> keys = ScreenTextTracker.extractAllKeys(widget.getMessage());
			if (!keys.isEmpty()) {
				return new PickResult(keys, widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight());
			}
		}

		return null;
	}

	private static AbstractWidget findWidgetAt(ContainerEventHandler container, double mouseX, double mouseY) {
		List<? extends GuiEventListener> children = container.children();
		for (int i = children.size() - 1; i >= 0; i--) {
			GuiEventListener child = children.get(i);
			if (child instanceof AbstractWidget widget && widget.isVisible() && widget.isMouseOver(mouseX, mouseY)) {
				if (child instanceof ContainerEventHandler nested) {
					AbstractWidget deeper = findWidgetAt(nested, mouseX, mouseY);
					if (deeper != null) {
						return deeper;
					}
				}
				if (!ScreenTextTracker.extractAllKeys(widget.getMessage()).isEmpty()) {
					return widget;
				}
			} else if (!(child instanceof AbstractWidget) && child instanceof ContainerEventHandler nested) {
				AbstractWidget deeper = findWidgetAt(nested, mouseX, mouseY);
				if (deeper != null) {
					return deeper;
				}
			}
		}
		return null;
	}

	public static PickResult resolveInWorld(Minecraft client) {
		if (client.level == null || client.hitResult == null) {
			return null;
		}
		HitResult hit = client.hitResult;
		if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult blockHit) {
			Block block = client.level.getBlockState(blockHit.getBlockPos()).getBlock();
			List<String> keys = ScreenTextTracker.extractAllKeys(block.getName());
			if (!keys.isEmpty()) {
				return new PickResult(keys, 0, 0, 0, 0);
			}
		} else if (hit.getType() == HitResult.Type.ENTITY && hit instanceof EntityHitResult entityHit) {
			Entity entity = entityHit.getEntity();
			Set<String> keys = new LinkedHashSet<>();
			String typeKey = entity.getType().getDescriptionId();
			if (typeKey != null && !typeKey.isEmpty()) {
				keys.add(typeKey);
			}
			keys.addAll(ScreenTextTracker.extractAllKeys(entity.getName()));
			if (!keys.isEmpty()) {
				return new PickResult(new ArrayList<>(keys), 0, 0, 0, 0);
			}
		}
		return null;
	}
}
