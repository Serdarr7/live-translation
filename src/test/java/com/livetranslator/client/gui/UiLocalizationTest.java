package com.livetranslator.client.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.livetranslator.client.lang.TranslationCategory;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class UiLocalizationTest {
	private static final Pattern KEY_FALLBACK_PATTERN = Pattern.compile(
			"\"(livetranslator\\.[a-z0-9_.]+)\"\\s*,\\s*\"((?:\\\\.|[^\"\\\\])*)\""
	);

	@Test
	void enUsLangFileContainsAllUiAndCategoryKeys() throws Exception {
		JsonObject lang;
		try (InputStream in = getClass().getClassLoader().getResourceAsStream("assets/livetranslator/lang/en_us.json")) {
			assertNotNull(in, "assets/livetranslator/lang/en_us.json must be on classpath");
			lang = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		}

		// Every entry in en_us.json must be a non-empty string
		for (Map.Entry<String, JsonElement> entry : lang.entrySet()) {
			assertTrue(entry.getValue().isJsonPrimitive(), "Non-string lang entry: " + entry.getKey());
			assertFalse(entry.getValue().getAsString().isEmpty(), "Empty lang entry: " + entry.getKey());
		}

		// Every TranslationCategory must have a matching entry in en_us.json
		for (TranslationCategory cat : TranslationCategory.values()) {
			String key = cat.translationKey();
			assertTrue(lang.has(key), "Missing category lang key: " + key);
			assertEquals(cat.displayName(), lang.get(key).getAsString(), "Category mismatch for " + key);
		}

		// Every livetranslator.* key referenced in client Java sources must exist in en_us.json with matching English fallback
		Path clientSrc = Path.of("src/client/java");
		assertTrue(Files.isDirectory(clientSrc));
		int checkedCount = 0;
		try (Stream<Path> walk = Files.walk(clientSrc)) {
			List<Path> javaFiles = walk.filter(p -> p.toString().endsWith(".java")).toList();
			for (Path file : javaFiles) {
				String content = Files.readString(file, StandardCharsets.UTF_8);
				Matcher m = KEY_FALLBACK_PATTERN.matcher(content);
				while (m.find()) {
					String key = m.group(1);
					String fallback = m.group(2).replace("\\\"", "\"").replace("\\\\", "\\");
					assertTrue(lang.has(key), "Missing key in en_us.json: " + key + " (from " + file.getFileName() + ")");
					assertEquals(fallback, lang.get(key).getAsString(),
							"Fallback text differs from en_us.json for " + key);
					checkedCount++;
				}
			}
		}
		assertTrue(checkedCount > 100, "Expected to verify >100 UI localization keys, verified " + checkedCount);
	}

	@Test
	void uiTextFallsBackCleanlyWithoutCrashingOnBadFormat() {
		assertEquals("Hello World", UiText.str("livetranslator.nonexistent.test_key", "Hello %s", "World"));
		// Malformed format pattern falls back gracefully without throwing
		assertEquals("Bad %d format", UiText.str("livetranslator.nonexistent.bad", "Bad %d format", "not_a_number"));
	}
}
