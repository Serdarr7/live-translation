package com.livetranslator.client.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TranslatorConfigTest {

	@Test
	void sanitizesLanguageCodesAndFolderNames() {
		assertEquals("fr_ca", TranslatorConfig.sanitizeLangCode("FR-CA"));
		assertEquals("custom_lang", TranslatorConfig.sanitizeLangCode("   "));
		assertEquals("custom_lang", TranslatorConfig.sanitizeLangCode("!!!"));
		assertNull(TranslatorConfig.sanitizeLangCodeOrNull("   "));
		assertEquals("cy_gb", TranslatorConfig.sanitizeLangCodeOrNull(" cy-gb! "));

		assertEquals("MyPack", TranslatorConfig.sanitizeFolderName("  ../My/Pack\\:*?\"<>|  "));
		assertEquals("Custom-Translation", TranslatorConfig.sanitizeFolderName("..."));
		assertEquals("Custom-Translation", TranslatorConfig.sanitizeFolderName(null));
		assertEquals("_CON", TranslatorConfig.sanitizeFolderName("CON"));
		assertEquals("_nul", TranslatorConfig.sanitizeFolderName("nul"));
		assertEquals("_COM1.pack", TranslatorConfig.sanitizeFolderName("COM1.pack"));
		assertEquals("CleanName", TranslatorConfig.sanitizeFolderName("Clean\u0000\u0007Name"));
	}

	@Test
	void savesAndLoadsConfigRoundTrip(@TempDir Path tempDir) {
		TranslatorConfig config = new TranslatorConfig(tempDir);
		assertFalse(config.isConfigured());

		config.updateProject(
				"Esperanto-Pack",
				"eo_uy",
				"Esperanto",
				"Worldwide",
				true,
				List.of("en_us", "FR-FR", "en_us", "invalid!!!")
		);
		config.setShowOriginalScript(true);

		assertTrue(Files.isRegularFile(config.getConfigPath()));
		assertTrue(config.isConfigured());
		assertEquals(List.of("en_us", "fr_fr", "invalid"), config.getReferenceLanguages());

		TranslatorConfig reloaded = new TranslatorConfig(tempDir);
		reloaded.load();

		assertTrue(reloaded.isConfigured());
		assertEquals("Esperanto-Pack", reloaded.getPackFolder());
		assertEquals("eo_uy", reloaded.getLanguageCode());
		assertEquals("Esperanto", reloaded.getLanguageName());
		assertEquals("Worldwide", reloaded.getLanguageRegion());
		assertTrue(reloaded.isBidirectional());
		assertTrue(reloaded.isShowOriginalScript());
		assertEquals(List.of("en_us", "fr_fr", "invalid"), reloaded.getReferenceLanguages());
	}

	@Test
	void ensuresDefaultReferenceLanguageAvoidsTargetLanguage(@TempDir Path tempDir) {
		TranslatorConfig config = new TranslatorConfig(tempDir);
		assertTrue(config.ensureDefaultReferenceLanguage("de_de"));
		assertEquals(List.of("de_de"), config.getReferenceLanguages());
		// Second call is a no-op since refs are non-empty
		assertFalse(config.ensureDefaultReferenceLanguage("fr_fr"));
		assertEquals(List.of("de_de"), config.getReferenceLanguages());

		TranslatorConfig sameAsTarget = new TranslatorConfig(tempDir);
		assertTrue(sameAsTarget.ensureDefaultReferenceLanguage("custom_lang"));
		assertEquals(List.of("en_us"), sameAsTarget.getReferenceLanguages());
	}

	@Test
	void remembersReferenceLanguagesPerPackAndLanguageCode(@TempDir Path tempDir) {
		TranslatorConfig config = new TranslatorConfig(tempDir);
		config.updateProject("Shared-Pack", "eo_uy", "Esperanto", "Worldwide", false, List.of("en_us", "nl_nl", "tr_tr"));
		config.updateProject("Shared-Pack", "fa_ir", "Persian", "Iran", true, List.of("en_us", "ar_sa"));

		assertEquals(List.of("en_us", "nl_nl", "tr_tr"), config.getProjectReferenceLanguages("Shared-Pack", "eo_uy"));
		assertEquals(List.of("en_us", "ar_sa"), config.getProjectReferenceLanguages("Shared-Pack", "fa_ir"));
		assertNull(config.getProjectReferenceLanguages("Other-Pack", "cy_gb"));

		TranslatorConfig reloaded = new TranslatorConfig(tempDir);
		reloaded.load();
		assertEquals(List.of("en_us", "nl_nl", "tr_tr"), reloaded.getProjectReferenceLanguages("Shared-Pack", "eo_uy"));
		assertEquals(List.of("en_us", "ar_sa"), reloaded.getProjectReferenceLanguages("Shared-Pack", "fa_ir"));
	}
}
