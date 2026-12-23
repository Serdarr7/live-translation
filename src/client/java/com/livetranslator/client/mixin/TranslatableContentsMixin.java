package com.livetranslator.client.mixin;

import com.livetranslator.client.LiveTranslatorClient;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Invalidates Minecraft's per-Component cached translation whenever the user
 * edits a string or toggles preview mode, so static final labels update immediately.
 */
@Mixin(TranslatableContents.class)
public abstract class TranslatableContentsMixin {
	@Shadow
	private Language decomposedWith;

	@Unique
	private int livetranslator$lastVersion = -1;

	@Inject(method = "decompose()V", at = @At("HEAD"))
	private void livetranslator$invalidateStaleCache(CallbackInfo ci) {
		int currentVersion = LiveTranslatorClient.TRANSLATION_VERSION.get();
		if (this.livetranslator$lastVersion != currentVersion) {
			this.livetranslator$lastVersion = currentVersion;
			this.decomposedWith = null;
		}
	}
}
