package com.livetranslator.client.mixin;

import com.livetranslator.client.LiveTranslatorClient;
import com.livetranslator.client.lang.ReferenceLanguageManager;
import com.livetranslator.client.lang.TranslationPackManager;
import net.minecraft.client.resources.language.ClientLanguage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLanguage.class)
public abstract class ClientLanguageMixin {
	@Inject(method = "getOrDefault(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", at = @At("HEAD"), cancellable = true)
	private void livetranslator$overrideGetOrDefault(String key, String fallback, CallbackInfoReturnable<String> cir) {
		TranslationPackManager pack = LiveTranslatorClient.packManager;
		if (pack == null) {
			return;
		}
		if (pack.isPreviewEnabled()) {
			String override = pack.get(key);
			if (override != null && !override.isEmpty()) {
				cir.setReturnValue(override);
				return;
			}
			if (pack.isRemoved(key) && LiveTranslatorClient.isTargetLanguageSelected()) {
				ReferenceLanguageManager refs = LiveTranslatorClient.refManager;
				if (refs != null && refs.isLoaded()) {
					String en = refs.getRaw("en_us", key);
					if (!en.isEmpty()) {
						cir.setReturnValue(en);
						return;
					}
				}
				cir.setReturnValue(fallback);
			}
			return;
		}
		// When preview is OFF and Minecraft itself is set to the target language,
		// temporarily show English so toggling preview always gives an instant A/B comparison.
		if (LiveTranslatorClient.isTargetLanguageSelected()) {
			ReferenceLanguageManager refs = LiveTranslatorClient.refManager;
			if (refs != null && refs.isLoaded()) {
				String en = refs.getRaw("en_us", key);
				if (!en.isEmpty()) {
					cir.setReturnValue(en);
				}
			}
		}
	}

	@Inject(method = "has(Ljava/lang/String;)Z", at = @At("HEAD"), cancellable = true)
	private void livetranslator$overrideHas(String key, CallbackInfoReturnable<Boolean> cir) {
		TranslationPackManager pack = LiveTranslatorClient.packManager;
		if (pack == null) {
			return;
		}
		if (pack.isPreviewEnabled()) {
			if (pack.has(key)) {
				cir.setReturnValue(true);
			} else if (pack.isRemoved(key) && LiveTranslatorClient.isTargetLanguageSelected()) {
				ReferenceLanguageManager refs = LiveTranslatorClient.refManager;
				boolean hasEn = refs != null && refs.isLoaded() && !refs.getRaw("en_us", key).isEmpty();
				cir.setReturnValue(hasEn);
			}
			return;
		}
		if (LiveTranslatorClient.isTargetLanguageSelected()) {
			ReferenceLanguageManager refs = LiveTranslatorClient.refManager;
			if (refs != null && refs.isLoaded()) {
				cir.setReturnValue(!refs.getRaw("en_us", key).isEmpty());
			}
		}
	}
}
