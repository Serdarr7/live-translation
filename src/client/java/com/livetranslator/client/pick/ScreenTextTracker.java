package com.livetranslator.client.pick;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Tracks screen bounding boxes of translatable Component text drawn in the current frame,
 * allowing click/hover picking of labels, titles, buttons, and messages rendered via GuiGraphicsExtractor.
 */
public final class ScreenTextTracker {
	private static final Set<String> WRAPPER_KEYS = Set.of(
			"options.generic_value",
			"options.percent_value",
			"options.percent_add_value",
			"options.pixel_value",
			"options.on.composed",
			"options.off.composed"
	);

	public record Region(List<String> keys, int x, int y, int width, int height) {
		public String primaryKey() {
			return keys.getFirst();
		}

		public boolean contains(double mx, double my) {
			return mx >= x - 2 && mx <= x + width + 2 && my >= y - 2 && my <= y + height + 2;
		}

		public int area() {
			return Math.max(1, width) * Math.max(1, height);
		}
	}

	private record PendingRegion(Component component, int x, int y, int width, int height) {
		boolean contains(double mx, double my) {
			return mx >= x - 2 && mx <= x + width + 2 && my >= y - 2 && my <= y + height + 2;
		}

		int area() {
			return Math.max(1, width) * Math.max(1, height);
		}
	}

	private static final List<PendingRegion> CURRENT_REGIONS = new ArrayList<>(128);
	private static volatile boolean trackingEnabled = false;

	private ScreenTextTracker() {
	}

	public static void setTrackingEnabled(boolean enabled) {
		trackingEnabled = enabled;
	}

	public static boolean isTrackingEnabled() {
		return trackingEnabled;
	}

	public static void beginFrame() {
		CURRENT_REGIONS.clear();
	}

	public static boolean hasTranslatableKey(Component component) {
		if (component == null) {
			return false;
		}
		if (component.getContents() instanceof TranslatableContents tc) {
			String key = tc.getKey();
			if (key != null && !key.isEmpty()) {
				return true;
			}
			for (Object arg : tc.getArgs()) {
				if (arg instanceof Component argComp && hasTranslatableKey(argComp)) {
					return true;
				}
			}
		}
		for (Component sibling : component.getSiblings()) {
			if (hasTranslatableKey(sibling)) {
				return true;
			}
		}
		return false;
	}

	public static void record(Component component, int x, int y, int width, int height) {
		if (!trackingEnabled || component == null || width <= 0 || height <= 0) {
			return;
		}
		if (CURRENT_REGIONS.size() < 512) {
			CURRENT_REGIONS.add(new PendingRegion(component, x, y, width, height));
		}
	}

	public static Region findAt(double mouseX, double mouseY) {
		PendingRegion best = null;
		for (int i = CURRENT_REGIONS.size() - 1; i >= 0; i--) {
			PendingRegion region = CURRENT_REGIONS.get(i);
			if (region.contains(mouseX, mouseY)) {
				if (best == null || region.area() < best.area()) {
					best = region;
				}
			}
		}
		if (best == null) {
			return null;
		}
		List<String> keys = extractAllKeys(best.component());
		if (!keys.isEmpty()) {
			return new Region(keys, best.x(), best.y(), best.width(), best.height());
		}
		Region fallback = null;
		int bestArea = Integer.MAX_VALUE;
		for (int i = CURRENT_REGIONS.size() - 1; i >= 0; i--) {
			PendingRegion region = CURRENT_REGIONS.get(i);
			if (region != best && region.contains(mouseX, mouseY) && region.area() < bestArea) {
				List<String> k = extractAllKeys(region.component());
				if (!k.isEmpty()) {
					fallback = new Region(k, region.x(), region.y(), region.width(), region.height());
					bestArea = region.area();
				}
			}
		}
		return fallback;
	}

	public static String extractFirstKey(Component component) {
		if (component == null) {
			return null;
		}
		if (component.getContents() instanceof TranslatableContents tc) {
			String key = tc.getKey();
			if (key != null && !key.isEmpty()) {
				return key;
			}
			for (Object arg : tc.getArgs()) {
				if (arg instanceof Component argComp) {
					String nested = extractFirstKey(argComp);
					if (nested != null) {
						return nested;
					}
				}
			}
		}
		for (Component sibling : component.getSiblings()) {
			String nested = extractFirstKey(sibling);
			if (nested != null) {
				return nested;
			}
		}
		return null;
	}

	public static List<String> extractAllKeys(Component component) {
		Set<String> keys = new LinkedHashSet<>();
		collectKeys(component, keys);
		return prioritizeKeys(keys);
	}

	/**
	 * Moves generic wrapper keys (like options.generic_value) to the end while preserving
	 * relative order, so the actual option/button label appears first in the picker popup.
	 */
	public static List<String> prioritizeKeys(Collection<String> rawKeys) {
		if (rawKeys == null || rawKeys.isEmpty()) {
			return List.of();
		}
		List<String> primary = new ArrayList<>(rawKeys.size());
		List<String> wrappers = null;
		for (String key : rawKeys) {
			if (key == null || key.isEmpty()) {
				continue;
			}
			if (WRAPPER_KEYS.contains(key)) {
				if (wrappers == null) {
					wrappers = new ArrayList<>(2);
				}
				wrappers.add(key);
			} else {
				primary.add(key);
			}
		}
		if (wrappers != null) {
			primary.addAll(wrappers);
		}
		return primary;
	}

	private static void collectKeys(Component component, Set<String> out) {
		if (component == null) {
			return;
		}
		if (component.getContents() instanceof TranslatableContents tc) {
			String key = tc.getKey();
			if (key != null && !key.isEmpty()) {
				out.add(key);
			}
			for (Object arg : tc.getArgs()) {
				if (arg instanceof Component argComp) {
					collectKeys(argComp, out);
				}
			}
		}
		for (Component sibling : component.getSiblings()) {
			collectKeys(sibling, out);
		}
	}
}
