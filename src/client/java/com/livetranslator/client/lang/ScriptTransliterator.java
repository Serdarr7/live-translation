package com.livetranslator.client.lang;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Offline Latin transliteration for non-Latin scripts used in Minecraft languages:
 * Cyrillic, Greek, Arabic/Jawi, Hebrew/Yiddish, Georgian, Ethiopic/Amharic,
 * Korean Hangul, Japanese Kana, Devanagari, Tamil, Kannada, Thai, Lao, and Gothic.
 */
final class ScriptTransliterator {
	private static final Map<Character, String> CYRILLIC = new HashMap<>();
	private static final Map<Character, String> GREEK = new HashMap<>();
	private static final Map<Character, String> ARABIC = new HashMap<>();
	private static final Map<Character, String> HEBREW = new HashMap<>();
	private static final Map<Character, String> YIDDISH = new HashMap<>();
	private static final Map<Character, String> GEORGIAN = new HashMap<>();
	private static final Map<Character, String> THAI = new HashMap<>();
	private static final Map<Character, String> LAO = new HashMap<>();
	private static final Map<Integer, String> GOTHIC = new HashMap<>();

	// Indic abugidas (consonant -> base without inherent 'a', vowel/matra maps)
	private static final Map<Character, String> DEVA_CONS = new HashMap<>();
	private static final Map<Character, String> DEVA_VOWEL = new HashMap<>();
	private static final Map<Character, String> DEVA_MATRA = new HashMap<>();

	private static final Map<Character, String> TAMIL_CONS = new HashMap<>();
	private static final Map<Character, String> TAMIL_VOWEL = new HashMap<>();
	private static final Map<Character, String> TAMIL_MATRA = new HashMap<>();

	private static final Map<Character, String> KANNADA_CONS = new HashMap<>();
	private static final Map<Character, String> KANNADA_VOWEL = new HashMap<>();
	private static final Map<Character, String> KANNADA_MATRA = new HashMap<>();

	// Japanese Hiragana (Katakana is shifted -0x60 into Hiragana)
	private static final Map<String, String> KANA_DIGRAPH = new HashMap<>();
	private static final Map<Character, String> KANA_SINGLE = new HashMap<>();

	// Korean Hangul Revised Romanization tables
	private static final String[] HANGUL_LEAD = {
			"g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h"
	};
	private static final String[] HANGUL_VOWEL = {
			"a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo",
			"u", "wo", "we", "wi", "yu", "eu", "ui", "i"
	};
	private static final String[] HANGUL_TAIL = {
			"", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "p", "l", "l", "p", "l",
			"m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t"
	};

	// Ethiopic/Amharic base consonants (indexed by (cp - 0x1200) / 8)
	private static final Map<Integer, String> ETHIOPIC_BASE = new HashMap<>();
	private static final String[] ETHIOPIC_VOWEL = {"e", "u", "i", "a", "ê", "", "o", "wa"};

	static {
		initCyrillic();
		initGreek();
		initArabic();
		initHebrewYiddish();
		initGeorgian();
		initEthiopic();
		initKana();
		initDevanagari();
		initTamil();
		initKannada();
		initThai();
		initLao();
		initGothic();
	}

	private ScriptTransliterator() {
	}

	static boolean containsTransliterableScript(String text) {
		if (text == null || text.isEmpty()) {
			return false;
		}
		for (int i = 0; i < text.length(); ) {
			int cp = text.codePointAt(i);
			i += Character.charCount(cp);
			if (isTransliterableCodePoint(cp)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isTransliterableCodePoint(int cp) {
		return (cp >= 0x0370 && cp <= 0x03FF)     // Greek
				|| (cp >= 0x0400 && cp <= 0x052F) // Cyrillic
				|| (cp >= 0x0530 && cp <= 0x058F) // Armenian
				|| (cp >= 0x0590 && cp <= 0x05FF) // Hebrew / Yiddish
				|| (cp >= 0x0600 && cp <= 0x06FF) // Arabic / Persian / Jawi
				|| (cp >= 0x0750 && cp <= 0x077F) // Arabic Supplement
				|| (cp >= 0x0900 && cp <= 0x097F) // Devanagari
				|| (cp >= 0x0B80 && cp <= 0x0BFF) // Tamil
				|| (cp >= 0x0C80 && cp <= 0x0CFF) // Kannada
				|| (cp >= 0x0E00 && cp <= 0x0E7F) // Thai
				|| (cp >= 0x0E80 && cp <= 0x0EFF) // Lao
				|| (cp >= 0x10A0 && cp <= 0x10FF) // Georgian
				|| (cp >= 0x1200 && cp <= 0x137F) // Ethiopic / Amharic
				|| (cp >= 0x1C90 && cp <= 0x1CBF) // Georgian Mtavruli
				|| (cp >= 0x3040 && cp <= 0x30FF) // Japanese Kana
				|| (cp >= 0xAC00 && cp <= 0xD7A3) // Korean Hangul
				|| (cp >= 0x10330 && cp <= 0x1034A); // Gothic
	}

	static String transliterateAuto(String langCode, String segment) {
		if (segment == null || segment.isEmpty()) {
			return "";
		}
		boolean isYiddish = langCode != null && (langCode.equalsIgnoreCase("yi")
				|| langCode.toLowerCase(Locale.ROOT).startsWith("yi_"));
		StringBuilder out = new StringBuilder(segment.length() + 12);
		int len = segment.length();

		for (int i = 0; i < len; ) {
			int cp = segment.codePointAt(i);
			int charCount = Character.charCount(cp);

			// Gothic (supplementary plane)
			if (cp >= 0x10330 && cp <= 0x1034A) {
				out.append(GOTHIC.getOrDefault(cp, segment.substring(i, i + charCount)));
				i += charCount;
				continue;
			}

			char ch = segment.charAt(i);

			// Korean Hangul syllables
			if (ch >= 0xAC00 && ch <= 0xD7A3) {
				int sIdx = ch - 0xAC00;
				int lead = sIdx / 588;
				int vowel = (sIdx % 588) / 28;
				int tail = sIdx % 28;
				out.append(HANGUL_LEAD[lead]).append(HANGUL_VOWEL[vowel]).append(HANGUL_TAIL[tail]);
				i++;
				continue;
			}

			// Ethiopic / Amharic syllabary
			if (ch >= 0x1200 && ch <= 0x135A) {
				int offset = ch - 0x1200;
				int baseIdx = offset / 8;
				int vowIdx = offset % 8;
				String cons = ETHIOPIC_BASE.get(baseIdx);
				if (cons != null) {
					out.append(cons).append(ETHIOPIC_VOWEL[vowIdx]);
				} else {
					out.append(ch);
				}
				i++;
				continue;
			}

			// Japanese Kana (Hiragana & Katakana)
			if ((ch >= 0x3040 && ch <= 0x30FF)) {
				int consumed = appendKana(segment, i, out);
				i += consumed;
				continue;
			}

			// Devanagari
			if (ch >= 0x0900 && ch <= 0x097F) {
				i += appendAbugida(segment, i, out, DEVA_CONS, DEVA_VOWEL, DEVA_MATRA, '\u094D');
				continue;
			}

			// Tamil
			if (ch >= 0x0B80 && ch <= 0x0BFF) {
				i += appendAbugida(segment, i, out, TAMIL_CONS, TAMIL_VOWEL, TAMIL_MATRA, '\u0BCD');
				continue;
			}

			// Kannada
			if (ch >= 0x0C80 && ch <= 0x0CFF) {
				i += appendAbugida(segment, i, out, KANNADA_CONS, KANNADA_VOWEL, KANNADA_MATRA, '\u0CCD');
				continue;
			}

			// Cyrillic
			if (ch >= 0x0400 && ch <= 0x052F) {
				appendCaseMapped(segment, i, CYRILLIC, out);
				i++;
				continue;
			}

			// Greek
			if (ch >= 0x0370 && ch <= 0x03FF) {
				appendCaseMapped(segment, i, GREEK, out);
				i++;
				continue;
			}

			// Armenian
			if (ch >= 0x0530 && ch <= 0x058F) {
				int end = i + 1;
				while (end < len) {
					char next = segment.charAt(end);
					if (next >= 0x0530 && next <= 0x058F) {
						end++;
					} else {
						break;
					}
				}
				out.append(Transliterator.transliterateArmenianSegment(segment.substring(i, end)));
				i = end;
				continue;
			}

			// Georgian (Mkhedruli & Mtavruli)
			if ((ch >= 0x10D0 && ch <= 0x10FA) || (ch >= 0x1C90 && ch <= 0x1CBA)) {
				char norm = (ch >= 0x1C90) ? (char) (ch - 0x1C90 + 0x10D0) : ch;
				out.append(GEORGIAN.getOrDefault(norm, String.valueOf(ch)));
				i++;
				continue;
			}

			// Hebrew / Yiddish
			if (ch >= 0x0590 && ch <= 0x05FF) {
				if (isYiddish && i + 1 < len) {
					char next = segment.charAt(i + 1);
					if (ch == 'ו' && next == 'ו') {
						out.append("v");
						i += 2;
						continue;
					} else if (ch == 'ו' && next == 'י') {
						out.append("oy");
						i += 2;
						continue;
					} else if (ch == 'י' && next == 'י') {
						out.append("ey");
						i += 2;
						continue;
					}
				}
				Map<Character, String> table = isYiddish ? YIDDISH : HEBREW;
				String mapped = table.get(ch);
				if (mapped != null) {
					out.append(mapped);
				} else if (ch >= 0x05D0 && ch <= 0x05EA) {
					out.append(ch);
				}
				// Skip Hebrew vowel/cantillation marks cleanly if not mapped
				i++;
				continue;
			}

			// Arabic / Jawi (general Arabic script)
			if ((ch >= 0x0600 && ch <= 0x06FF) || (ch >= 0x0750 && ch <= 0x077F)) {
				String mapped = ARABIC.get(ch);
				if (mapped != null) {
					out.append(mapped);
				} else if (ch >= 0x064B && ch <= 0x065F) {
					// Short vowel diacritics handled in ARABIC map; ignore other marks
				} else {
					out.append(ch);
				}
				i++;
				continue;
			}

			// Thai (reorder preposed leading vowels เ แ โ ใ ไ after following consonant)
			if (ch >= 0x0E00 && ch <= 0x0E7F) {
				if (isThaiLeadingVowel(ch) && i + 1 < len) {
					char next = segment.charAt(i + 1);
					if (isThaiConsonant(next)) {
						String cons = THAI.get(next);
						String vow = THAI.get(ch);
						if (cons != null) {
							out.append(cons);
						}
						if (vow != null) {
							out.append(vow);
						}
						i += 2;
						continue;
					}
				}
				String mapped = THAI.get(ch);
				if (mapped != null) {
					out.append(mapped);
				}
				i++;
				continue;
			}

			// Lao (reorder preposed leading vowels ເ ແ ໂ ໃ ໄ after following consonant)
			if (ch >= 0x0E80 && ch <= 0x0EFF) {
				if (isLaoLeadingVowel(ch) && i + 1 < len) {
					char next = segment.charAt(i + 1);
					if (isLaoConsonant(next)) {
						String cons = LAO.get(next);
						String vow = LAO.get(ch);
						if (cons != null) {
							out.append(cons);
						}
						if (vow != null) {
							out.append(vow);
						}
						i += 2;
						continue;
					}
				}
				String mapped = LAO.get(ch);
				if (mapped != null) {
					out.append(mapped);
				}
				i++;
				continue;
			}

			out.append(segment, i, i + charCount);
			i += charCount;
		}

		return out.toString();
	}

	private static void appendCaseMapped(String text, int i, Map<Character, String> table, StringBuilder out) {
		char raw = text.charAt(i);
		boolean isUpper = Character.isUpperCase(raw);
		char lower = Character.toLowerCase(raw);
		String mapped = table.get(lower);
		if (mapped == null) {
			out.append(raw);
			return;
		}
		if (isUpper && !mapped.isEmpty()) {
			boolean nextUpper = i + 1 < text.length() && Character.isLetter(text.charAt(i + 1))
					&& Character.isUpperCase(text.charAt(i + 1));
			if (nextUpper) {
				mapped = mapped.toUpperCase(Locale.ROOT);
			} else {
				mapped = Character.toUpperCase(mapped.charAt(0)) + mapped.substring(1);
			}
		}
		out.append(mapped);
	}

	private static int appendAbugida(String text, int i, StringBuilder out,
									 Map<Character, String> consMap,
									 Map<Character, String> vowelMap,
									 Map<Character, String> matraMap,
									 char virama) {
		char ch = text.charAt(i);
		String cons = consMap.get(ch);
		if (cons != null) {
			out.append(cons);
			if (i + 1 < text.length()) {
				char next = text.charAt(i + 1);
				if (next == virama) {
					return 2; // Virama suppresses inherent 'a'
				}
				String matra = matraMap.get(next);
				if (matra != null) {
					out.append(matra);
					return 2;
				}
			}
			out.append('a');
			return 1;
		}
		String vowel = vowelMap.get(ch);
		if (vowel != null) {
			out.append(vowel);
			return 1;
		}
		String matra = matraMap.get(ch);
		if (matra != null) {
			out.append(matra);
			return 1;
		}
		if (ch != virama) {
			out.append(ch);
		}
		return 1;
	}

	private static char toHiragana(char ch) {
		if (ch >= 0x30A1 && ch <= 0x30F6) {
			return (char) (ch - 0x60);
		}
		return ch;
	}

	private static int appendKana(String text, int i, StringBuilder out) {
		char raw = text.charAt(i);
		if (raw == 'ー') {
			// Katakana prolonged sound mark repeats previous vowel
			if (!out.isEmpty()) {
				char prev = out.charAt(out.length() - 1);
				if ("aeiou".indexOf(prev) >= 0) {
					out.append(prev);
				}
			}
			return 1;
		}
		if (raw == '・') {
			out.append(' ');
			return 1;
		}
		char h1 = toHiragana(raw);
		// Sokuon (っ / ッ) doubles next consonant
		if (h1 == 'っ' && i + 1 < text.length()) {
			char nextH = toHiragana(text.charAt(i + 1));
			String nextRomaji = KANA_SINGLE.get(nextH);
			if (nextRomaji != null && !nextRomaji.isEmpty()) {
				char first = nextRomaji.charAt(0);
				out.append(first == 'c' ? 't' : first);
			}
			return 1;
		}
		// Check 2-char kana digraphs (e.g. きゃ, シャ, ティ)
		if (i + 1 < text.length()) {
			char h2 = toHiragana(text.charAt(i + 1));
			String digraph = KANA_DIGRAPH.get("" + h1 + h2);
			if (digraph != null) {
				out.append(digraph);
				return 2;
			}
		}
		String single = KANA_SINGLE.get(h1);
		if (single != null) {
			out.append(single);
		} else {
			out.append(raw);
		}
		return 1;
	}

	private static void initCyrillic() {
		CYRILLIC.put('а', "a"); CYRILLIC.put('б', "b"); CYRILLIC.put('в', "v");
		CYRILLIC.put('г', "g"); CYRILLIC.put('ґ', "g"); CYRILLIC.put('д', "d");
		CYRILLIC.put('е', "e"); CYRILLIC.put('ё', "yo"); CYRILLIC.put('є', "ye");
		CYRILLIC.put('ж', "zh"); CYRILLIC.put('з', "z"); CYRILLIC.put('и', "i");
		CYRILLIC.put('і', "i"); CYRILLIC.put('ї', "yi"); CYRILLIC.put('й', "y");
		CYRILLIC.put('к', "k"); CYRILLIC.put('қ', "q"); CYRILLIC.put('л', "l");
		CYRILLIC.put('љ', "lj"); CYRILLIC.put('м', "m"); CYRILLIC.put('н', "n");
		CYRILLIC.put('њ', "nj"); CYRILLIC.put('ң', "ng"); CYRILLIC.put('ҥ', "ng");
		CYRILLIC.put('о', "o"); CYRILLIC.put('ө', "ö"); CYRILLIC.put('п', "p");
		CYRILLIC.put('р', "r"); CYRILLIC.put('с', "s"); CYRILLIC.put('т', "t");
		CYRILLIC.put('у', "u"); CYRILLIC.put('ў', "w"); CYRILLIC.put('ү', "ü");
		CYRILLIC.put('ұ', "u"); CYRILLIC.put('ф', "f"); CYRILLIC.put('х', "kh");
		CYRILLIC.put('һ', "h"); CYRILLIC.put('ц', "ts"); CYRILLIC.put('ч', "ch");
		CYRILLIC.put('џ', "dzh"); CYRILLIC.put('ш', "sh"); CYRILLIC.put('щ', "shch");
		CYRILLIC.put('ъ', ""); CYRILLIC.put('ы', "y"); CYRILLIC.put('ь', "");
		CYRILLIC.put('э', "e"); CYRILLIC.put('ю', "yu"); CYRILLIC.put('я', "ya");
		CYRILLIC.put('ђ', "dj"); CYRILLIC.put('ј', "j"); CYRILLIC.put('ћ', "c");
		CYRILLIC.put('ѓ', "gj"); CYRILLIC.put('ѕ', "dz"); CYRILLIC.put('ќ', "kj");
		CYRILLIC.put('ә', "ä"); CYRILLIC.put('ғ', "gh"); CYRILLIC.put('ҕ', "gh");
		CYRILLIC.put('җ', "j"); CYRILLIC.put('ҙ', "z"); CYRILLIC.put('ҡ', "q");
		CYRILLIC.put('ҫ', "s"); CYRILLIC.put('ӗ', "e");
		CYRILLIC.put('ӑ', "a"); CYRILLIC.put('ӳ', "ü"); CYRILLIC.put('ѣ', "e");
		CYRILLIC.put('ѳ', "f"); CYRILLIC.put('ѵ', "i");
	}

	private static void initGreek() {
		GREEK.put('α', "a"); GREEK.put('ά', "a"); GREEK.put('β', "v");
		GREEK.put('γ', "g"); GREEK.put('δ', "d"); GREEK.put('ε', "e");
		GREEK.put('έ', "e"); GREEK.put('ζ', "z"); GREEK.put('η', "i");
		GREEK.put('ή', "i"); GREEK.put('θ', "th"); GREEK.put('ι', "i");
		GREEK.put('ί', "i"); GREEK.put('ϊ', "i"); GREEK.put('ΐ', "i");
		GREEK.put('κ', "k"); GREEK.put('λ', "l"); GREEK.put('μ', "m");
		GREEK.put('ν', "n"); GREEK.put('ξ', "x"); GREEK.put('ο', "o");
		GREEK.put('ό', "o"); GREEK.put('π', "p"); GREEK.put('ρ', "r");
		GREEK.put('σ', "s"); GREEK.put('ς', "s"); GREEK.put('τ', "t");
		GREEK.put('υ', "y"); GREEK.put('ύ', "y"); GREEK.put('ϋ', "y");
		GREEK.put('ΰ', "y"); GREEK.put('φ', "f"); GREEK.put('χ', "ch");
		GREEK.put('ψ', "ps"); GREEK.put('ω', "o"); GREEK.put('ώ', "o");
	}

	private static void initArabic() {
		ARABIC.put('ا', "a"); ARABIC.put('أ', "a"); ARABIC.put('إ', "i");
		ARABIC.put('آ', "aa"); ARABIC.put('ء', "'"); ARABIC.put('ؤ', "u");
		ARABIC.put('ئ', "i"); ARABIC.put('ب', "b"); ARABIC.put('پ', "p");
		ARABIC.put('ت', "t"); ARABIC.put('ة', "a"); ARABIC.put('ث', "th");
		ARABIC.put('ج', "j"); ARABIC.put('چ', "ch"); ARABIC.put('ح', "h");
		ARABIC.put('خ', "kh"); ARABIC.put('د', "d"); ARABIC.put('ذ', "dh");
		ARABIC.put('ر', "r"); ARABIC.put('ز', "z"); ARABIC.put('ژ', "zh");
		ARABIC.put('س', "s"); ARABIC.put('ش', "sh"); ARABIC.put('ص', "s");
		ARABIC.put('ض', "d"); ARABIC.put('ط', "t"); ARABIC.put('ظ', "z");
		ARABIC.put('ع', "'"); ARABIC.put('غ', "gh"); ARABIC.put('ڠ', "ng");
		ARABIC.put('ف', "f"); ARABIC.put('ڤ', "p"); ARABIC.put('ق', "q");
		ARABIC.put('ك', "k"); ARABIC.put('ک', "k"); ARABIC.put('گ', "g");
		ARABIC.put('ڬ', "g"); ARABIC.put('ل', "l"); ARABIC.put('م', "m");
		ARABIC.put('ن', "n"); ARABIC.put('ڽ', "ny"); ARABIC.put('ه', "h");
		ARABIC.put('و', "w"); ARABIC.put('ي', "y"); ARABIC.put('ی', "y");
		ARABIC.put('ى', "a"); ARABIC.put('َ', "a"); ARABIC.put('ُ', "u");
		ARABIC.put('ِ', "i"); ARABIC.put('ً', "an"); ARABIC.put('ٌ', "un");
		ARABIC.put('ٍ', "in"); ARABIC.put('ْ', ""); ARABIC.put('ـ', "");
		ARABIC.put('،', ","); ARABIC.put('؛', ";"); ARABIC.put('؟', "?");
		for (int d = 0; d <= 9; d++) {
			ARABIC.put((char) ('٠' + d), String.valueOf(d));
			ARABIC.put((char) ('۰' + d), String.valueOf(d));
		}
	}

	private static void initHebrewYiddish() {
		HEBREW.put('א', "'"); HEBREW.put('ב', "b"); HEBREW.put('ג', "g");
		HEBREW.put('ד', "d"); HEBREW.put('ה', "h"); HEBREW.put('ו', "v");
		HEBREW.put('ז', "z"); HEBREW.put('ח', "kh"); HEBREW.put('ט', "t");
		HEBREW.put('י', "y"); HEBREW.put('כ', "k"); HEBREW.put('ך', "kh");
		HEBREW.put('ל', "l"); HEBREW.put('מ', "m"); HEBREW.put('ם', "m");
		HEBREW.put('נ', "n"); HEBREW.put('ן', "n"); HEBREW.put('ס', "s");
		HEBREW.put('ע', "'"); HEBREW.put('פ', "p"); HEBREW.put('ף', "f");
		HEBREW.put('צ', "ts"); HEBREW.put('ץ', "ts"); HEBREW.put('ק', "k");
		HEBREW.put('ר', "r"); HEBREW.put('ש', "sh"); HEBREW.put('ת', "t");

		YIDDISH.putAll(HEBREW);
		YIDDISH.put('א', "a"); YIDDISH.put('ע', "e"); YIDDISH.put('ו', "u");
		YIDDISH.put('י', "i"); YIDDISH.put('כ', "kh");
	}

	private static void initGeorgian() {
		GEORGIAN.put('ა', "a"); GEORGIAN.put('ბ', "b"); GEORGIAN.put('გ', "g");
		GEORGIAN.put('დ', "d"); GEORGIAN.put('ე', "e"); GEORGIAN.put('ვ', "v");
		GEORGIAN.put('ზ', "z"); GEORGIAN.put('თ', "t"); GEORGIAN.put('ი', "i");
		GEORGIAN.put('კ', "k'"); GEORGIAN.put('ლ', "l"); GEORGIAN.put('მ', "m");
		GEORGIAN.put('ნ', "n"); GEORGIAN.put('ო', "o"); GEORGIAN.put('პ', "p'");
		GEORGIAN.put('ჟ', "zh"); GEORGIAN.put('რ', "r"); GEORGIAN.put('ს', "s");
		GEORGIAN.put('ტ', "t'"); GEORGIAN.put('უ', "u"); GEORGIAN.put('ფ', "p");
		GEORGIAN.put('ქ', "k"); GEORGIAN.put('ღ', "gh"); GEORGIAN.put('ყ', "q'");
		GEORGIAN.put('შ', "sh"); GEORGIAN.put('ჩ', "ch"); GEORGIAN.put('ც', "ts");
		GEORGIAN.put('ძ', "dz"); GEORGIAN.put('წ', "ts'"); GEORGIAN.put('ჭ', "ch'");
		GEORGIAN.put('ხ', "kh"); GEORGIAN.put('ჯ', "j"); GEORGIAN.put('ჰ', "h");
	}

	private static void initEthiopic() {
		ETHIOPIC_BASE.put(0, "h"); ETHIOPIC_BASE.put(1, "l"); ETHIOPIC_BASE.put(2, "h");
		ETHIOPIC_BASE.put(3, "m"); ETHIOPIC_BASE.put(4, "s"); ETHIOPIC_BASE.put(5, "r");
		ETHIOPIC_BASE.put(6, "s"); ETHIOPIC_BASE.put(7, "sh"); ETHIOPIC_BASE.put(8, "q");
		ETHIOPIC_BASE.put(12, "b"); ETHIOPIC_BASE.put(13, "v"); ETHIOPIC_BASE.put(14, "t");
		ETHIOPIC_BASE.put(15, "ch"); ETHIOPIC_BASE.put(16, "h"); ETHIOPIC_BASE.put(18, "n");
		ETHIOPIC_BASE.put(19, "ny"); ETHIOPIC_BASE.put(20, ""); ETHIOPIC_BASE.put(21, "k");
		ETHIOPIC_BASE.put(23, "kh"); ETHIOPIC_BASE.put(24, "kw"); ETHIOPIC_BASE.put(25, "w");
		ETHIOPIC_BASE.put(26, ""); ETHIOPIC_BASE.put(27, "z");
		ETHIOPIC_BASE.put(28, "zh"); ETHIOPIC_BASE.put(29, "y"); ETHIOPIC_BASE.put(30, "d");
		ETHIOPIC_BASE.put(32, "j"); ETHIOPIC_BASE.put(33, "g"); ETHIOPIC_BASE.put(36, "t'");
		ETHIOPIC_BASE.put(37, "ch'"); ETHIOPIC_BASE.put(38, "p'"); ETHIOPIC_BASE.put(39, "ts'");
		ETHIOPIC_BASE.put(40, "ts'"); ETHIOPIC_BASE.put(41, "f"); ETHIOPIC_BASE.put(42, "p");
	}

	private static void initKana() {
		KANA_SINGLE.put('あ', "a"); KANA_SINGLE.put('い', "i"); KANA_SINGLE.put('う', "u");
		KANA_SINGLE.put('え', "e"); KANA_SINGLE.put('お', "o");
		KANA_SINGLE.put('ぁ', "a"); KANA_SINGLE.put('ぃ', "i"); KANA_SINGLE.put('ぅ', "u");
		KANA_SINGLE.put('ぇ', "e"); KANA_SINGLE.put('ぉ', "o");
		KANA_SINGLE.put('か', "ka"); KANA_SINGLE.put('き', "ki"); KANA_SINGLE.put('く', "ku");
		KANA_SINGLE.put('け', "ke"); KANA_SINGLE.put('こ', "ko");
		KANA_SINGLE.put('が', "ga"); KANA_SINGLE.put('ぎ', "gi"); KANA_SINGLE.put('ぐ', "gu");
		KANA_SINGLE.put('げ', "ge"); KANA_SINGLE.put('ご', "go");
		KANA_SINGLE.put('さ', "sa"); KANA_SINGLE.put('し', "shi"); KANA_SINGLE.put('す', "su");
		KANA_SINGLE.put('せ', "se"); KANA_SINGLE.put('そ', "so");
		KANA_SINGLE.put('ざ', "za"); KANA_SINGLE.put('じ', "ji"); KANA_SINGLE.put('ず', "zu");
		KANA_SINGLE.put('ぜ', "ze"); KANA_SINGLE.put('ぞ', "zo");
		KANA_SINGLE.put('た', "ta"); KANA_SINGLE.put('ち', "chi"); KANA_SINGLE.put('つ', "tsu");
		KANA_SINGLE.put('て', "te"); KANA_SINGLE.put('と', "to");
		KANA_SINGLE.put('だ', "da"); KANA_SINGLE.put('ぢ', "ji"); KANA_SINGLE.put('づ', "zu");
		KANA_SINGLE.put('で', "de"); KANA_SINGLE.put('ど', "do");
		KANA_SINGLE.put('な', "na"); KANA_SINGLE.put('に', "ni"); KANA_SINGLE.put('ぬ', "nu");
		KANA_SINGLE.put('ね', "ne"); KANA_SINGLE.put('の', "no");
		KANA_SINGLE.put('は', "ha"); KANA_SINGLE.put('ひ', "hi"); KANA_SINGLE.put('ふ', "fu");
		KANA_SINGLE.put('へ', "he"); KANA_SINGLE.put('ほ', "ho");
		KANA_SINGLE.put('ば', "ba"); KANA_SINGLE.put('び', "bi"); KANA_SINGLE.put('ぶ', "bu");
		KANA_SINGLE.put('べ', "be"); KANA_SINGLE.put('ぼ', "bo");
		KANA_SINGLE.put('ぱ', "pa"); KANA_SINGLE.put('ぴ', "pi"); KANA_SINGLE.put('ぷ', "pu");
		KANA_SINGLE.put('ぺ', "pe"); KANA_SINGLE.put('ぽ', "po");
		KANA_SINGLE.put('ま', "ma"); KANA_SINGLE.put('み', "mi"); KANA_SINGLE.put('む', "mu");
		KANA_SINGLE.put('め', "me"); KANA_SINGLE.put('も', "mo");
		KANA_SINGLE.put('や', "ya"); KANA_SINGLE.put('ゆ', "yu"); KANA_SINGLE.put('よ', "yo");
		KANA_SINGLE.put('ゃ', "ya"); KANA_SINGLE.put('ゅ', "yu"); KANA_SINGLE.put('ょ', "yo");
		KANA_SINGLE.put('ら', "ra"); KANA_SINGLE.put('り', "ri"); KANA_SINGLE.put('る', "ru");
		KANA_SINGLE.put('れ', "re"); KANA_SINGLE.put('ろ', "ro");
		KANA_SINGLE.put('わ', "wa"); KANA_SINGLE.put('ゐ', "wi"); KANA_SINGLE.put('ゑ', "we");
		KANA_SINGLE.put('を', "wo"); KANA_SINGLE.put('ん', "n"); KANA_SINGLE.put('ゔ', "vu");

		KANA_DIGRAPH.put("きゃ", "kya"); KANA_DIGRAPH.put("きゅ", "kyu"); KANA_DIGRAPH.put("きょ", "kyo");
		KANA_DIGRAPH.put("ぎゃ", "gya"); KANA_DIGRAPH.put("ぎゅ", "gyu"); KANA_DIGRAPH.put("ぎょ", "gyo");
		KANA_DIGRAPH.put("しゃ", "sha"); KANA_DIGRAPH.put("しゅ", "shu"); KANA_DIGRAPH.put("しょ", "sho");
		KANA_DIGRAPH.put("じゃ", "ja"); KANA_DIGRAPH.put("じゅ", "ju"); KANA_DIGRAPH.put("じょ", "jo");
		KANA_DIGRAPH.put("ちゃ", "cha"); KANA_DIGRAPH.put("ちゅ", "chu"); KANA_DIGRAPH.put("ちょ", "cho");
		KANA_DIGRAPH.put("にゃ", "nya"); KANA_DIGRAPH.put("にゅ", "nyu"); KANA_DIGRAPH.put("にょ", "nyo");
		KANA_DIGRAPH.put("ひゃ", "hya"); KANA_DIGRAPH.put("ひゅ", "hyu"); KANA_DIGRAPH.put("ひょ", "hyo");
		KANA_DIGRAPH.put("びゃ", "bya"); KANA_DIGRAPH.put("びゅ", "byu"); KANA_DIGRAPH.put("びょ", "byo");
		KANA_DIGRAPH.put("ぴゃ", "pya"); KANA_DIGRAPH.put("ぴゅ", "pyu"); KANA_DIGRAPH.put("ぴょ", "pyo");
		KANA_DIGRAPH.put("みゃ", "mya"); KANA_DIGRAPH.put("みゅ", "myu"); KANA_DIGRAPH.put("みょ", "myo");
		KANA_DIGRAPH.put("りゃ", "rya"); KANA_DIGRAPH.put("りゅ", "ryu"); KANA_DIGRAPH.put("りょ", "ryo");
		KANA_DIGRAPH.put("てぃ", "ti"); KANA_DIGRAPH.put("でぃ", "di"); KANA_DIGRAPH.put("ふぁ", "fa");
		KANA_DIGRAPH.put("ふぃ", "fi"); KANA_DIGRAPH.put("ふぇ", "fe"); KANA_DIGRAPH.put("ふぉ", "fo");
		KANA_DIGRAPH.put("しぇ", "she"); KANA_DIGRAPH.put("じぇ", "je"); KANA_DIGRAPH.put("ちぇ", "che");
	}

	private static void initDevanagari() {
		DEVA_VOWEL.put('अ', "a"); DEVA_VOWEL.put('आ', "aa"); DEVA_VOWEL.put('इ', "i");
		DEVA_VOWEL.put('ई', "ii"); DEVA_VOWEL.put('उ', "u"); DEVA_VOWEL.put('ऊ', "uu");
		DEVA_VOWEL.put('ऋ', "ri"); DEVA_VOWEL.put('ए', "e"); DEVA_VOWEL.put('ऐ', "ai");
		DEVA_VOWEL.put('ओ', "o"); DEVA_VOWEL.put('औ', "au"); DEVA_VOWEL.put('ऑ', "o");
		DEVA_VOWEL.put('ऍ', "e"); DEVA_VOWEL.put('ं', "n"); DEVA_VOWEL.put('ँ', "n");
		DEVA_VOWEL.put('ः', "h"); DEVA_VOWEL.put('।', ".");

		DEVA_MATRA.put('ा', "aa"); DEVA_MATRA.put('ि', "i"); DEVA_MATRA.put('ी', "ii");
		DEVA_MATRA.put('ु', "u"); DEVA_MATRA.put('ू', "uu"); DEVA_MATRA.put('ृ', "ri");
		DEVA_MATRA.put('े', "e"); DEVA_MATRA.put('ै', "ai"); DEVA_MATRA.put('ो', "o");
		DEVA_MATRA.put('ौ', "au"); DEVA_MATRA.put('ॉ', "o"); DEVA_MATRA.put('ॅ', "e");

		DEVA_CONS.put('क', "k"); DEVA_CONS.put('ख', "kh"); DEVA_CONS.put('ग', "g");
		DEVA_CONS.put('घ', "gh"); DEVA_CONS.put('ङ', "ng"); DEVA_CONS.put('च', "ch");
		DEVA_CONS.put('छ', "chh"); DEVA_CONS.put('ज', "j"); DEVA_CONS.put('झ', "jh");
		DEVA_CONS.put('ञ', "ny"); DEVA_CONS.put('ट', "t"); DEVA_CONS.put('ठ', "th");
		DEVA_CONS.put('ड', "d"); DEVA_CONS.put('ढ', "dh"); DEVA_CONS.put('ण', "n");
		DEVA_CONS.put('त', "t"); DEVA_CONS.put('थ', "th"); DEVA_CONS.put('द', "d");
		DEVA_CONS.put('ध', "dh"); DEVA_CONS.put('न', "n"); DEVA_CONS.put('प', "p");
		DEVA_CONS.put('फ', "ph"); DEVA_CONS.put('ब', "b"); DEVA_CONS.put('भ', "bh");
		DEVA_CONS.put('म', "m"); DEVA_CONS.put('य', "y"); DEVA_CONS.put('र', "r");
		DEVA_CONS.put('ल', "l"); DEVA_CONS.put('व', "v"); DEVA_CONS.put('श', "sh");
		DEVA_CONS.put('ष', "sh"); DEVA_CONS.put('स', "s"); DEVA_CONS.put('ह', "h");
		DEVA_CONS.put('ळ', "l"); DEVA_CONS.put('\u0958', "q"); DEVA_CONS.put('\u0959', "kh");
		DEVA_CONS.put('\u095A', "gh"); DEVA_CONS.put('\u095B', "z"); DEVA_CONS.put('\u095C', "r");
		DEVA_CONS.put('\u095D', "rh"); DEVA_CONS.put('\u095E', "f");
	}

	private static void initTamil() {
		TAMIL_VOWEL.put('அ', "a"); TAMIL_VOWEL.put('ஆ', "aa"); TAMIL_VOWEL.put('இ', "i");
		TAMIL_VOWEL.put('ஈ', "ii"); TAMIL_VOWEL.put('உ', "u"); TAMIL_VOWEL.put('ஊ', "uu");
		TAMIL_VOWEL.put('எ', "e"); TAMIL_VOWEL.put('ஏ', "ee"); TAMIL_VOWEL.put('ஐ', "ai");
		TAMIL_VOWEL.put('ஒ', "o"); TAMIL_VOWEL.put('ஓ', "oo"); TAMIL_VOWEL.put('ஔ', "au");
		TAMIL_VOWEL.put('ஃ', "h");

		TAMIL_MATRA.put('ா', "aa"); TAMIL_MATRA.put('ி', "i"); TAMIL_MATRA.put('ீ', "ii");
		TAMIL_MATRA.put('ு', "u"); TAMIL_MATRA.put('ூ', "uu"); TAMIL_MATRA.put('ெ', "e");
		TAMIL_MATRA.put('ே', "ee"); TAMIL_MATRA.put('ை', "ai"); TAMIL_MATRA.put('ொ', "o");
		TAMIL_MATRA.put('ோ', "oo"); TAMIL_MATRA.put('ௌ', "au");

		TAMIL_CONS.put('க', "k"); TAMIL_CONS.put('ங', "ng"); TAMIL_CONS.put('ச', "ch");
		TAMIL_CONS.put('ஞ', "ny"); TAMIL_CONS.put('ட', "t"); TAMIL_CONS.put('ண', "n");
		TAMIL_CONS.put('த', "th"); TAMIL_CONS.put('ந', "n"); TAMIL_CONS.put('ப', "p");
		TAMIL_CONS.put('ம', "m"); TAMIL_CONS.put('ய', "y"); TAMIL_CONS.put('ர', "r");
		TAMIL_CONS.put('ல', "l"); TAMIL_CONS.put('வ', "v"); TAMIL_CONS.put('ழ', "zh");
		TAMIL_CONS.put('ள', "l"); TAMIL_CONS.put('ற', "r"); TAMIL_CONS.put('ன', "n");
		TAMIL_CONS.put('ஜ', "j"); TAMIL_CONS.put('ஷ', "sh"); TAMIL_CONS.put('ஸ', "s");
		TAMIL_CONS.put('ஹ', "h");
	}

	private static void initKannada() {
		KANNADA_VOWEL.put('ಅ', "a"); KANNADA_VOWEL.put('ಆ', "aa"); KANNADA_VOWEL.put('ಇ', "i");
		KANNADA_VOWEL.put('ಈ', "ii"); KANNADA_VOWEL.put('ಉ', "u"); KANNADA_VOWEL.put('ಊ', "uu");
		KANNADA_VOWEL.put('ಋ', "ri"); KANNADA_VOWEL.put('ಎ', "e"); KANNADA_VOWEL.put('ಏ', "ee");
		KANNADA_VOWEL.put('ಐ', "ai"); KANNADA_VOWEL.put('ಒ', "o"); KANNADA_VOWEL.put('ಓ', "oo");
		KANNADA_VOWEL.put('ಔ', "au"); KANNADA_VOWEL.put('ಂ', "m"); KANNADA_VOWEL.put('ಃ', "h");

		KANNADA_MATRA.put('ಾ', "aa"); KANNADA_MATRA.put('ಿ', "i"); KANNADA_MATRA.put('ೀ', "ii");
		KANNADA_MATRA.put('ು', "u"); KANNADA_MATRA.put('ೂ', "uu"); KANNADA_MATRA.put('ೃ', "ri");
		KANNADA_MATRA.put('ೆ', "e"); KANNADA_MATRA.put('ೇ', "ee"); KANNADA_MATRA.put('ೈ', "ai");
		KANNADA_MATRA.put('ೊ', "o"); KANNADA_MATRA.put('ೋ', "oo"); KANNADA_MATRA.put('ೌ', "au");

		KANNADA_CONS.put('ಕ', "k"); KANNADA_CONS.put('ಖ', "kh"); KANNADA_CONS.put('ಗ', "g");
		KANNADA_CONS.put('ಘ', "gh"); KANNADA_CONS.put('ಙ', "ng"); KANNADA_CONS.put('ಚ', "ch");
		KANNADA_CONS.put('ಛ', "chh"); KANNADA_CONS.put('ಜ', "j"); KANNADA_CONS.put('ಝ', "jh");
		KANNADA_CONS.put('ಞ', "ny"); KANNADA_CONS.put('ಟ', "t"); KANNADA_CONS.put('ಠ', "th");
		KANNADA_CONS.put('ಡ', "d"); KANNADA_CONS.put('ಢ', "dh"); KANNADA_CONS.put('ಣ', "n");
		KANNADA_CONS.put('ತ', "t"); KANNADA_CONS.put('ಥ', "th"); KANNADA_CONS.put('ದ', "d");
		KANNADA_CONS.put('ಧ', "dh"); KANNADA_CONS.put('ನ', "n"); KANNADA_CONS.put('ಪ', "p");
		KANNADA_CONS.put('ಫ', "ph"); KANNADA_CONS.put('ಬ', "b"); KANNADA_CONS.put('ಭ', "bh");
		KANNADA_CONS.put('ಮ', "m"); KANNADA_CONS.put('ಯ', "y"); KANNADA_CONS.put('ರ', "r");
		KANNADA_CONS.put('ಲ', "l"); KANNADA_CONS.put('ವ', "v"); KANNADA_CONS.put('ಶ', "sh");
		KANNADA_CONS.put('ಷ', "sh"); KANNADA_CONS.put('ಸ', "s"); KANNADA_CONS.put('ಹ', "h");
		KANNADA_CONS.put('ಳ', "l");
	}

	private static void initThai() {
		THAI.put('ก', "k"); THAI.put('ข', "kh"); THAI.put('ค', "kh"); THAI.put('ง', "ng");
		THAI.put('จ', "ch"); THAI.put('ฉ', "ch"); THAI.put('ช', "ch"); THAI.put('ซ', "s");
		THAI.put('ญ', "y"); THAI.put('ฎ', "d"); THAI.put('ฏ', "t"); THAI.put('ฐ', "th");
		THAI.put('ฑ', "th"); THAI.put('ฒ', "th"); THAI.put('ณ', "n"); THAI.put('ด', "d");
		THAI.put('ต', "t"); THAI.put('ถ', "th"); THAI.put('ท', "th"); THAI.put('ธ', "th");
		THAI.put('น', "n"); THAI.put('บ', "b"); THAI.put('ป', "p"); THAI.put('ผ', "ph");
		THAI.put('ฝ', "f"); THAI.put('พ', "ph"); THAI.put('ฟ', "f"); THAI.put('ภ', "ph");
		THAI.put('ม', "m"); THAI.put('ย', "y"); THAI.put('ร', "r"); THAI.put('ล', "l");
		THAI.put('ว', "w"); THAI.put('ศ', "s"); THAI.put('ษ', "s"); THAI.put('ส', "s");
		THAI.put('ห', "h"); THAI.put('ฬ', "l"); THAI.put('อ', "o"); THAI.put('ฮ', "h");
		THAI.put('ะ', "a"); THAI.put('ั', "a"); THAI.put('า', "aa"); THAI.put('ำ', "am");
		THAI.put('ิ', "i"); THAI.put('ี', "ii"); THAI.put('ึ', "ue"); THAI.put('ื', "ue");
		THAI.put('ุ', "u"); THAI.put('ู', "uu"); THAI.put('เ', "e"); THAI.put('แ', "ae");
		THAI.put('โ', "o"); THAI.put('ใ', "ai"); THAI.put('ไ', "ai");
	}

	private static void initLao() {
		LAO.put('ກ', "k"); LAO.put('ຂ', "kh"); LAO.put('ຄ', "kh"); LAO.put('ງ', "ng");
		LAO.put('ຈ', "ch"); LAO.put('ສ', "s"); LAO.put('ຊ', "s"); LAO.put('ຍ', "ny");
		LAO.put('ດ', "d"); LAO.put('ຕ', "t"); LAO.put('ຖ', "th"); LAO.put('ທ', "th");
		LAO.put('ນ', "n"); LAO.put('ບ', "b"); LAO.put('ປ', "p"); LAO.put('ຜ', "ph");
		LAO.put('ຝ', "f"); LAO.put('ພ', "ph"); LAO.put('ຟ', "f"); LAO.put('ມ', "m");
		LAO.put('ຢ', "y"); LAO.put('ຣ', "r"); LAO.put('ລ', "l"); LAO.put('ວ', "v");
		LAO.put('ຫ', "h"); LAO.put('ອ', "o"); LAO.put('ຮ', "h");
		LAO.put('ະ', "a"); LAO.put('ັ', "a"); LAO.put('າ', "aa"); LAO.put('ຳ', "am");
		LAO.put('ິ', "i"); LAO.put('ີ', "ii"); LAO.put('ຶ', "ue"); LAO.put('ື', "ue");
		LAO.put('ຸ', "u"); LAO.put('ູ', "uu"); LAO.put('ເ', "e"); LAO.put('ແ', "ae");
		LAO.put('ໂ', "o"); LAO.put('ໃ', "ai"); LAO.put('ໄ', "ai");
	}

	private static boolean isThaiLeadingVowel(char ch) {
		return ch == 'เ' || ch == 'แ' || ch == 'โ' || ch == 'ใ' || ch == 'ไ';
	}

	private static boolean isThaiConsonant(char ch) {
		return ch >= 0x0E01 && ch <= 0x0E2E;
	}

	private static boolean isLaoLeadingVowel(char ch) {
		return ch == 'ເ' || ch == 'ແ' || ch == 'ໂ' || ch == 'ໃ' || ch == 'ໄ';
	}

	private static boolean isLaoConsonant(char ch) {
		return ch >= 0x0E81 && ch <= 0x0EAE;
	}

	private static void initGothic() {
		String[] letters = {
				"a", "b", "g", "d", "e", "q", "z", "h", "th", "i", "k", "l", "m", "n",
				"j", "u", "p", "90", "r", "s", "t", "w", "f", "x", "hw", "o", "900"
		};
		for (int i = 0; i < letters.length; i++) {
			GOTHIC.put(0x10330 + i, letters[i]);
		}
	}
}
