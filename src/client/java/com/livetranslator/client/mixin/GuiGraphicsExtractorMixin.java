package com.livetranslator.client.mixin;

import com.livetranslator.client.pick.ScreenTextTracker;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GuiGraphicsExtractor.class)
public abstract class GuiGraphicsExtractorMixin {
	@Unique
	private int livetranslator$wrapStartY;

	@Unique
	private boolean livetranslator$wrapTrack;

	// Note: text(Font, Component, int, int, int) and textWithBackdrop(...) both delegate directly to this 6-arg overload.
	@Inject(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V", at = @At("HEAD"))
	private void livetranslator$trackText(Font font, Component text, int x, int y, int color, boolean shadow, CallbackInfo ci) {
		if (ScreenTextTracker.isTrackingEnabled() && ScreenTextTracker.hasTranslatableKey(text)) {
			ScreenTextTracker.record(text, x, y, font.width(text), font.lineHeight);
		}
	}

	@Inject(method = "centeredText(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V", at = @At("HEAD"))
	private void livetranslator$trackCenteredText(Font font, Component text, int centerX, int y, int color, CallbackInfo ci) {
		if (ScreenTextTracker.isTrackingEnabled() && ScreenTextTracker.hasTranslatableKey(text)) {
			int w = font.width(text);
			ScreenTextTracker.record(text, centerX - w / 2, y, w, font.lineHeight);
		}
	}

	// Note: 6-arg textWithWordWrap delegates to this 7-arg overload, which splits to FormattedCharSequence lines
	// (so it does not trigger the Component text(...) injector above). Capture start Y at HEAD and compute
	// rendered height from the returned bottom Y at RETURN to avoid calling font.split(...) twice per frame.
	@Inject(method = "textWithWordWrap(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/FormattedText;IIIIZ)I", at = @At("HEAD"))
	private void livetranslator$beginWordWrapTrack(Font font, FormattedText text, int x, int y, int maxWidth, int color,
												   boolean shadow, CallbackInfoReturnable<Integer> cir) {
		if (ScreenTextTracker.isTrackingEnabled() && text instanceof Component comp && ScreenTextTracker.hasTranslatableKey(comp)) {
			this.livetranslator$wrapStartY = y;
			this.livetranslator$wrapTrack = true;
		} else {
			this.livetranslator$wrapTrack = false;
		}
	}

	@Inject(method = "textWithWordWrap(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/FormattedText;IIIIZ)I", at = @At("RETURN"))
	private void livetranslator$finishWordWrapTrack(Font font, FormattedText text, int x, int y, int maxWidth, int color,
													boolean shadow, CallbackInfoReturnable<Integer> cir) {
		if (this.livetranslator$wrapTrack) {
			this.livetranslator$wrapTrack = false;
			if (text instanceof Component comp) {
				int startY = this.livetranslator$wrapStartY;
				int h = Math.max(font.lineHeight, cir.getReturnValueI() - startY);
				int w = Math.min(Math.max(1, maxWidth), font.width(comp));
				ScreenTextTracker.record(comp, x, startY, w, h);
			}
		}
	}
}
