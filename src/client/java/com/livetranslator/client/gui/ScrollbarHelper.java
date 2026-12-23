package com.livetranslator.client.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Reusable vertical scrollbar with hover highlight, click-to-jump track, and draggable thumb.
 * Works identically for row-based scroll offsets and pixel-based scroll offsets.
 */
public final class ScrollbarHelper {
	public static final int DEFAULT_WIDTH = 6;
	private static final int MIN_THUMB_H = 16;

	private int trackX;
	private int trackY;
	private int trackW = DEFAULT_WIDTH;
	private int trackH;
	private int totalSize;
	private int visibleSize;
	private int scrollOffset;
	private int maxScroll;
	private int thumbY;
	private int thumbH;

	private boolean dragging = false;
	private double dragGrabOffset = 0.0;

	public void update(int trackX, int trackY, int trackW, int trackH, int totalSize, int visibleSize, int scrollOffset) {
		this.trackX = trackX;
		this.trackY = trackY;
		this.trackW = Math.max(3, trackW);
		this.trackH = Math.max(0, trackH);
		this.totalSize = Math.max(0, totalSize);
		this.visibleSize = Math.max(1, visibleSize);
		this.maxScroll = Math.max(0, this.totalSize - this.visibleSize);
		this.scrollOffset = clamp(scrollOffset, 0, this.maxScroll);

		if (this.maxScroll <= 0 || this.trackH <= 0) {
			this.thumbH = 0;
			this.thumbY = this.trackY;
			this.dragging = false;
			return;
		}
		this.thumbH = Math.min(this.trackH, Math.max(MIN_THUMB_H,
				(int) Math.round(this.trackH * (this.visibleSize / (double) this.totalSize))));
		int travel = Math.max(0, this.trackH - this.thumbH);
		this.thumbY = this.trackY + (int) Math.round(travel * (this.scrollOffset / (double) this.maxScroll));
	}

	public boolean isVisible() {
		return maxScroll > 0 && trackH > 0;
	}

	public boolean isDragging() {
		return dragging;
	}

	public int getTrackX() {
		return trackX;
	}

	public int getThumbY() {
		return thumbY;
	}

	public int getThumbH() {
		return thumbH;
	}

	public int getMaxScroll() {
		return maxScroll;
	}

	public boolean hitTest(double mouseX, double mouseY) {
		if (!isVisible()) {
			return false;
		}
		// Give 2px left forgiveness so grabbing a slim scrollbar is effortless
		return mouseX >= trackX - 2 && mouseX <= trackX + trackW + 1
				&& mouseY >= trackY && mouseY <= trackY + trackH;
	}

	/**
	 * Handles a left-mouse click on the scrollbar.
	 * Returns the updated scroll offset if the scrollbar consumed the click, or -1 otherwise.
	 */
	public int mouseClicked(double mouseX, double mouseY) {
		if (!hitTest(mouseX, mouseY)) {
			return -1;
		}
		dragging = true;
		if (mouseY >= thumbY && mouseY <= thumbY + thumbH) {
			dragGrabOffset = mouseY - thumbY;
			return scrollOffset;
		}
		// Clicked on track above/below thumb: jump thumb center to pointer
		dragGrabOffset = thumbH / 2.0;
		return computeScrollForMouseY(mouseY);
	}

	/**
	 * Handles mouse dragging while the thumb is grabbed.
	 * Returns the updated scroll offset, or -1 if this scrollbar is not currently being dragged.
	 */
	public int mouseDragged(double mouseY) {
		if (!dragging || !isVisible()) {
			return -1;
		}
		return computeScrollForMouseY(mouseY);
	}

	public boolean mouseReleased() {
		if (dragging) {
			dragging = false;
			return true;
		}
		return false;
	}

	private int computeScrollForMouseY(double mouseY) {
		int travel = trackH - thumbH;
		if (travel <= 0 || maxScroll <= 0) {
			scrollOffset = 0;
			thumbY = trackY;
			return 0;
		}
		double desiredThumbTop = mouseY - dragGrabOffset;
		double ratio = (desiredThumbTop - trackY) / (double) travel;
		ratio = Math.max(0.0, Math.min(1.0, ratio));
		scrollOffset = clamp((int) Math.round(ratio * maxScroll), 0, maxScroll);
		thumbY = trackY + (int) Math.round(travel * (scrollOffset / (double) maxScroll));
		return scrollOffset;
	}

	public void render(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (!isVisible()) {
			return;
		}
		boolean hovered = hitTest(mouseX, mouseY);
		graphics.fill(trackX, trackY, trackX + trackW, trackY + trackH, 0xFF1A202C);
		int thumbColor;
		if (dragging) {
			thumbColor = 0xFF7CE8B5;
		} else if (hovered) {
			thumbColor = 0xFF669686;
		} else {
			thumbColor = 0xFF4B6B60;
		}
		graphics.fill(trackX, thumbY, trackX + trackW, thumbY + thumbH, thumbColor);
	}

	private static int clamp(int val, int min, int max) {
		return Math.max(min, Math.min(max, val));
	}
}
