package com.livetranslator.client.lang;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline transliteration helper converting non-Latin scripts (Persian, Armenian,
 * Cyrillic, Greek, Arabic/Jawi, Hebrew/Yiddish, Georgian, Ethiopic/Amharic,
 * Korean Hangul, Japanese Kana, Devanagari, Tamil, Kannada, Thai, Lao, Gothic)
 * into readable Latin characters while preserving Minecraft format specifiers
 * (%s, %1$s, %d, etc.) and formatting codes (§a).
 */
public final class Transliterator {
	private static final Pattern PROTECTED_TOKEN = Pattern.compile(
			"(%(?:\\d+\\$)?[-#+0,(]*(?:\\d+)?(?:\\.\\d+)?[a-zA-Z%]|§[0-9a-fk-orA-FK-OR])"
	);

	private static final Pattern PERSIAN_WORD = Pattern.compile(
			"[\\u0600-\\u06FF\\uFB50-\\uFDFF\\uFE70-\\uFEFF\\u200C\\u200D]+"
	);

	private static final Map<Character, String> ARMENIAN_SINGLE = new HashMap<>();
	private static final Map<Character, String> PERSIAN_CHAR = new HashMap<>();
	private static final Map<String, String> PERSIAN_LEXICON = new HashMap<>();

	private static final java.util.Set<String> KNOWN_NON_LATIN_LANGS = java.util.Set.of(
			"hy_am", "fa_ir", "ar_sa", "zlm_arab", "el_gr",
			"he_il", "yi_de", "ka_ge", "am_et", "got_de",
			"hi_in", "ta_in", "kn_in", "th_th", "lo_la",
			"ko_kr", "ja_jp",
			"ru_ru", "uk_ua", "be_by", "bg_bg", "sr_sp", "mk_mk",
			"kk_kz", "ky_kg", "mn_mn", "tt_ru", "ba_ru", "cv_cu",
			"sah_sah", "rpr", "ry_ua"
	);

	static {
		// Eastern Armenian alphabet (lowercase) mapped to readable Latin
		ARMENIAN_SINGLE.put('ա', "a");
		ARMENIAN_SINGLE.put('բ', "b");
		ARMENIAN_SINGLE.put('գ', "g");
		ARMENIAN_SINGLE.put('դ', "d");
		ARMENIAN_SINGLE.put('ե', "e");   // initial -> ye
		ARMENIAN_SINGLE.put('զ', "z");
		ARMENIAN_SINGLE.put('է', "ê");
		ARMENIAN_SINGLE.put('ը', "ə");
		ARMENIAN_SINGLE.put('թ', "t'");
		ARMENIAN_SINGLE.put('ժ', "j");
		ARMENIAN_SINGLE.put('ի', "i");
		ARMENIAN_SINGLE.put('լ', "l");
		ARMENIAN_SINGLE.put('խ', "x");
		ARMENIAN_SINGLE.put('ծ', "ts");
		ARMENIAN_SINGLE.put('կ', "k");
		ARMENIAN_SINGLE.put('հ', "h");
		ARMENIAN_SINGLE.put('ձ', "dz");
		ARMENIAN_SINGLE.put('ղ', "ğ");
		ARMENIAN_SINGLE.put('ճ', "ç");
		ARMENIAN_SINGLE.put('մ', "m");
		ARMENIAN_SINGLE.put('յ', "y");
		ARMENIAN_SINGLE.put('ն', "n");
		ARMENIAN_SINGLE.put('շ', "ş");
		ARMENIAN_SINGLE.put('ո', "o");   // initial -> vo (unless ու -> u)
		ARMENIAN_SINGLE.put('չ', "ç'");
		ARMENIAN_SINGLE.put('պ', "p");
		ARMENIAN_SINGLE.put('ջ', "c");
		ARMENIAN_SINGLE.put('ռ', "rr");
		ARMENIAN_SINGLE.put('ս', "s");
		ARMENIAN_SINGLE.put('վ', "v");
		ARMENIAN_SINGLE.put('տ', "t");
		ARMENIAN_SINGLE.put('ր', "r");
		ARMENIAN_SINGLE.put('ց', "ts'");
		ARMENIAN_SINGLE.put('ւ', "v");
		ARMENIAN_SINGLE.put('փ', "p'");
		ARMENIAN_SINGLE.put('ք', "k'");
		ARMENIAN_SINGLE.put('օ', "o");
		ARMENIAN_SINGLE.put('ֆ', "f");
		ARMENIAN_SINGLE.put('և', "ev");
		// Armenian punctuation
		ARMENIAN_SINGLE.put('։', ".");
		ARMENIAN_SINGLE.put('՝', ",");
		ARMENIAN_SINGLE.put('՜', "!");
		ARMENIAN_SINGLE.put('՞', "?");
		ARMENIAN_SINGLE.put('«', "\"");
		ARMENIAN_SINGLE.put('»', "\"");
		ARMENIAN_SINGLE.put('․', ".");
		ARMENIAN_SINGLE.put('՟', "'");
		ARMENIAN_SINGLE.put('՛', "");
		ARMENIAN_SINGLE.put('ՙ', "'");

		// Persian/Arabic script character map
		PERSIAN_CHAR.put('آ', "a");
		PERSIAN_CHAR.put('ا', "a");
		PERSIAN_CHAR.put('أ', "a");
		PERSIAN_CHAR.put('إ', "e");
		PERSIAN_CHAR.put('ب', "b");
		PERSIAN_CHAR.put('پ', "p");
		PERSIAN_CHAR.put('ت', "t");
		PERSIAN_CHAR.put('ط', "t");
		PERSIAN_CHAR.put('ث', "s");
		PERSIAN_CHAR.put('س', "s");
		PERSIAN_CHAR.put('ص', "s");
		PERSIAN_CHAR.put('ج', "c");
		PERSIAN_CHAR.put('چ', "ç");
		PERSIAN_CHAR.put('ح', "h");
		PERSIAN_CHAR.put('ه', "h");
		PERSIAN_CHAR.put('ة', "e");
		PERSIAN_CHAR.put('ۀ', "e");
		PERSIAN_CHAR.put('خ', "x");
		PERSIAN_CHAR.put('د', "d");
		PERSIAN_CHAR.put('ذ', "z");
		PERSIAN_CHAR.put('ز', "z");
		PERSIAN_CHAR.put('ض', "z");
		PERSIAN_CHAR.put('ظ', "z");
		PERSIAN_CHAR.put('ژ', "j");
		PERSIAN_CHAR.put('ر', "r");
		PERSIAN_CHAR.put('ش', "ş");
		PERSIAN_CHAR.put('ع', "'");
		PERSIAN_CHAR.put('غ', "ğ");
		PERSIAN_CHAR.put('ف', "f");
		PERSIAN_CHAR.put('ق', "q");
		PERSIAN_CHAR.put('ک', "k");
		PERSIAN_CHAR.put('ك', "k");
		PERSIAN_CHAR.put('گ', "g");
		PERSIAN_CHAR.put('ل', "l");
		PERSIAN_CHAR.put('م', "m");
		PERSIAN_CHAR.put('ن', "n");
		PERSIAN_CHAR.put('و', "u");
		PERSIAN_CHAR.put('ؤ', "o");
		PERSIAN_CHAR.put('ی', "i");
		PERSIAN_CHAR.put('ي', "i");
		PERSIAN_CHAR.put('ئ', "'");
		PERSIAN_CHAR.put('ء', "'");
		PERSIAN_CHAR.put('ى', "a");
		// Diacritics (if present)
		PERSIAN_CHAR.put('\u064E', "a"); // fatha
		PERSIAN_CHAR.put('\u0650', "e"); // kasra
		PERSIAN_CHAR.put('\u064F', "o"); // damma
		PERSIAN_CHAR.put('\u064B', "an");
		PERSIAN_CHAR.put('\u0651', "");  // shadda handled in logic
		PERSIAN_CHAR.put('\u0652', "");  // sukun
		PERSIAN_CHAR.put('\u200C', "-"); // ZWNJ
		PERSIAN_CHAR.put('\u200D', "");  // ZWJ
		// Persian punctuation & digits
		PERSIAN_CHAR.put('،', ",");
		PERSIAN_CHAR.put('؛', ";");
		PERSIAN_CHAR.put('؟', "?");
		PERSIAN_CHAR.put('«', "\"");
		PERSIAN_CHAR.put('»', "\"");
		PERSIAN_CHAR.put('۰', "0");
		PERSIAN_CHAR.put('۱', "1");
		PERSIAN_CHAR.put('۲', "2");
		PERSIAN_CHAR.put('۳', "3");
		PERSIAN_CHAR.put('۴', "4");
		PERSIAN_CHAR.put('۵', "5");
		PERSIAN_CHAR.put('۶', "6");
		PERSIAN_CHAR.put('۷', "7");
		PERSIAN_CHAR.put('۸', "8");
		PERSIAN_CHAR.put('۹', "9");
		PERSIAN_CHAR.put('٠', "0");
		PERSIAN_CHAR.put('١', "1");
		PERSIAN_CHAR.put('٢', "2");
		PERSIAN_CHAR.put('٣', "3");
		PERSIAN_CHAR.put('٤', "4");
		PERSIAN_CHAR.put('٥', "5");
		PERSIAN_CHAR.put('٦', "6");
		PERSIAN_CHAR.put('٧', "7");
		PERSIAN_CHAR.put('٨', "8");
		PERSIAN_CHAR.put('٩', "9");

		// High-frequency Minecraft Persian words with natural short vowels
		initPersianLexicon();
	}

	private static void initPersianLexicon() {
		// Materials & blocks
		PERSIAN_LEXICON.put("بلوک", "blok");
		PERSIAN_LEXICON.put("سنگ", "sang");
		PERSIAN_LEXICON.put("سنگریزه", "sangrize");
		PERSIAN_LEXICON.put("آجر", "acor");
		PERSIAN_LEXICON.put("آجری", "acori");
		PERSIAN_LEXICON.put("چوب", "çub");
		PERSIAN_LEXICON.put("چوبی", "çubi");
		PERSIAN_LEXICON.put("تخته", "taxte");
		PERSIAN_LEXICON.put("کنده", "konde");
		PERSIAN_LEXICON.put("درخت", "deraxt");
		PERSIAN_LEXICON.put("برگ", "barg");
		PERSIAN_LEXICON.put("نهال", "nahal");
		PERSIAN_LEXICON.put("بلوط", "balut");
		PERSIAN_LEXICON.put("صنوبر", "senobar");
		PERSIAN_LEXICON.put("توس", "tus");
		PERSIAN_LEXICON.put("جنگلی", "cangali");
		PERSIAN_LEXICON.put("اقاقیا", "aqaqiya");
		PERSIAN_LEXICON.put("گیلاس", "gilas");
		PERSIAN_LEXICON.put("آهن", "ahan");
		PERSIAN_LEXICON.put("آهنی", "ahani");
		PERSIAN_LEXICON.put("طلا", "tala");
		PERSIAN_LEXICON.put("طلایی", "talayi");
		PERSIAN_LEXICON.put("الماس", "almas");
		PERSIAN_LEXICON.put("الماسی", "almasi");
		PERSIAN_LEXICON.put("مس", "mes");
		PERSIAN_LEXICON.put("مسی", "mesi");
		PERSIAN_LEXICON.put("زمرد", "zomorrod");
		PERSIAN_LEXICON.put("زغال", "zoğal");
		PERSIAN_LEXICON.put("خاک", "xak");
		PERSIAN_LEXICON.put("چمن", "çaman");
		PERSIAN_LEXICON.put("شن", "şen");
		PERSIAN_LEXICON.put("ماسه", "mase");
		PERSIAN_LEXICON.put("شیشه", "şişe");
		PERSIAN_LEXICON.put("شیشه‌ای", "şişeyi");
		PERSIAN_LEXICON.put("پشم", "paşm");
		PERSIAN_LEXICON.put("بتن", "beton");
		PERSIAN_LEXICON.put("خشت", "xeşt");
		PERSIAN_LEXICON.put("گل", "gel");
		PERSIAN_LEXICON.put("برف", "barf");
		PERSIAN_LEXICON.put("یخ", "yax");
		PERSIAN_LEXICON.put("آب", "ab");
		PERSIAN_LEXICON.put("گدازه", "godaze");
		PERSIAN_LEXICON.put("آتش", "ateş");
		PERSIAN_LEXICON.put("دود", "dud");
		PERSIAN_LEXICON.put("نور", "nur");
		PERSIAN_LEXICON.put("پله", "pelle");
		PERSIAN_LEXICON.put("پلکان", "pellekan");
		PERSIAN_LEXICON.put("نردبان", "nardeban");
		PERSIAN_LEXICON.put("حصار", "hesar");
		PERSIAN_LEXICON.put("نرده", "narde");
		PERSIAN_LEXICON.put("دیوار", "divar");
		PERSIAN_LEXICON.put("در", "dar");
		PERSIAN_LEXICON.put("دریچه", "dariçe");
		PERSIAN_LEXICON.put("دکمه", "dokme");
		PERSIAN_LEXICON.put("صفحه", "safhe");
		PERSIAN_LEXICON.put("فشار", "feşar");
		PERSIAN_LEXICON.put("صندوق", "sanduq");
		PERSIAN_LEXICON.put("صندوقچه", "sanduqçe");
		PERSIAN_LEXICON.put("تخت", "taxt");
		PERSIAN_LEXICON.put("کوره", "kure");
		PERSIAN_LEXICON.put("میز", "miz");
		PERSIAN_LEXICON.put("کار", "kar");
		PERSIAN_LEXICON.put("مشعل", "maş'al");
		PERSIAN_LEXICON.put("فانوس", "fanus");
		PERSIAN_LEXICON.put("شمع", "şam'");
		PERSIAN_LEXICON.put("فرش", "farş");
		PERSIAN_LEXICON.put("پرچم", "parçam");
		PERSIAN_LEXICON.put("تابلو", "tablo");
		PERSIAN_LEXICON.put("نقاشی", "naqqaşi");
		PERSIAN_LEXICON.put("کتاب", "ketab");
		PERSIAN_LEXICON.put("کاغذ", "kağaz");
		PERSIAN_LEXICON.put("زنگ", "zang");
		PERSIAN_LEXICON.put("ساعت", "sa'at");
		PERSIAN_LEXICON.put("قطب‌نما", "qotb-noma");
		PERSIAN_LEXICON.put("نقشه", "naqşe");
		PERSIAN_LEXICON.put("سنگ‌چینی", "sang-çini");
		PERSIAN_LEXICON.put("صیقلی", "seyqali");
		PERSIAN_LEXICON.put("تراش‌خورده", "taraş-xorde");
		PERSIAN_LEXICON.put("خام", "xam");
		PERSIAN_LEXICON.put("پخته", "poxte");
		PERSIAN_LEXICON.put("معمولی", "ma'muli");
		PERSIAN_LEXICON.put("طبیعی", "tabi'i");
		PERSIAN_LEXICON.put("سقف", "saqf");
		PERSIAN_LEXICON.put("کف", "kaf");
		PERSIAN_LEXICON.put("تیره", "tire");
		PERSIAN_LEXICON.put("روشن", "roşan");
		PERSIAN_LEXICON.put("بزرگ", "bozorg");
		PERSIAN_LEXICON.put("کوچک", "kuçek");
		PERSIAN_LEXICON.put("عادی", "adi");
		PERSIAN_LEXICON.put("قدیمی", "qadimi");
		PERSIAN_LEXICON.put("جدید", "cadid");
		PERSIAN_LEXICON.put("کثیف", "kasif");
		PERSIAN_LEXICON.put("خیس", "xis");
		PERSIAN_LEXICON.put("خشک", "xoşk");
		PERSIAN_LEXICON.put("گرم", "garm");
		PERSIAN_LEXICON.put("سرد", "sard");
		PERSIAN_LEXICON.put("شکسته", "şekaste");
		PERSIAN_LEXICON.put("معلق", "mo'allaq");
		PERSIAN_LEXICON.put("آویزان", "avizan");
		PERSIAN_LEXICON.put("پوست‌کنده", "pust-kande");
		PERSIAN_LEXICON.put("سوراخ", "surax");
		PERSIAN_LEXICON.put("گیاه", "giyah");
		PERSIAN_LEXICON.put("تخم", "toxm");
		PERSIAN_LEXICON.put("دانه", "dane");
		PERSIAN_LEXICON.put("ریشه", "rişe");
		PERSIAN_LEXICON.put("قارچ", "qarç");
		PERSIAN_LEXICON.put("بامبو", "bambu");
		PERSIAN_LEXICON.put("کاکتوس", "kaktus");
		PERSIAN_LEXICON.put("ساقه", "saqe");

		// Tools, weapons, armor
		PERSIAN_LEXICON.put("شمشیر", "şamşir");
		PERSIAN_LEXICON.put("کلنگ", "kolang");
		PERSIAN_LEXICON.put("تبر", "tabar");
		PERSIAN_LEXICON.put("بیل", "bil");
		PERSIAN_LEXICON.put("کج‌بیل", "kac-bil");
		PERSIAN_LEXICON.put("کمان", "kaman");
		PERSIAN_LEXICON.put("تیر", "tir");
		PERSIAN_LEXICON.put("سپر", "separ");
		PERSIAN_LEXICON.put("کلاه", "kolah");
		PERSIAN_LEXICON.put("کلاه‌خود", "kolah-xod");
		PERSIAN_LEXICON.put("زره", "zereh");
		PERSIAN_LEXICON.put("شلوار", "şalvar");
		PERSIAN_LEXICON.put("چکمه", "çekme");
		PERSIAN_LEXICON.put("قیچی", "qeyçi");
		PERSIAN_LEXICON.put("سطل", "satl");
		PERSIAN_LEXICON.put("قایق", "qayeq");
		PERSIAN_LEXICON.put("واگن", "vagon");
		PERSIAN_LEXICON.put("ریل", "reyl");
		PERSIAN_LEXICON.put("طناب", "tanab");
		PERSIAN_LEXICON.put("بطری", "botri");
		PERSIAN_LEXICON.put("کاسه", "kase");
		PERSIAN_LEXICON.put("معجون", "ma'cun");
		PERSIAN_LEXICON.put("شمش", "şemş");
		PERSIAN_LEXICON.put("چرم", "çarm");
		PERSIAN_LEXICON.put("پر", "par");
		PERSIAN_LEXICON.put("استخوان", "ostoxan");
		PERSIAN_LEXICON.put("رشته", "reşte");
		PERSIAN_LEXICON.put("نخ", "nax");
		PERSIAN_LEXICON.put("کلید", "kelid");

		// Food & creatures
		PERSIAN_LEXICON.put("نان", "nan");
		PERSIAN_LEXICON.put("سیب", "sib");
		PERSIAN_LEXICON.put("هویج", "havic");
		PERSIAN_LEXICON.put("سیب‌زمینی", "sib-zamini");
		PERSIAN_LEXICON.put("گوشت", "guşt");
		PERSIAN_LEXICON.put("ماهی", "mahi");
		PERSIAN_LEXICON.put("مرغ", "morğ");
		PERSIAN_LEXICON.put("شیر", "şir");
		PERSIAN_LEXICON.put("عسل", "asal");
		PERSIAN_LEXICON.put("شکر", "şekar");
		PERSIAN_LEXICON.put("کیک", "keyk");
		PERSIAN_LEXICON.put("سوپ", "sup");
		PERSIAN_LEXICON.put("خورش", "xoreş");
		PERSIAN_LEXICON.put("گندم", "gandom");
		PERSIAN_LEXICON.put("گاو", "gav");
		PERSIAN_LEXICON.put("گوسفند", "gusfand");
		PERSIAN_LEXICON.put("خوک", "xuk");
		PERSIAN_LEXICON.put("گرگ", "gorg");
		PERSIAN_LEXICON.put("گربه", "gorbe");
		PERSIAN_LEXICON.put("اسب", "asp");
		PERSIAN_LEXICON.put("الاغ", "olağ");
		PERSIAN_LEXICON.put("خرگوش", "xarguş");
		PERSIAN_LEXICON.put("روباه", "rubah");
		PERSIAN_LEXICON.put("خرس", "xers");
		PERSIAN_LEXICON.put("زنبور", "zanbur");
		PERSIAN_LEXICON.put("عنکبوت", "ankabut");
		PERSIAN_LEXICON.put("اسکلت", "eskelet");
		PERSIAN_LEXICON.put("زامبی", "zambi");
		PERSIAN_LEXICON.put("روستایی", "rustayi");
		PERSIAN_LEXICON.put("بازیکن", "bazikon");
		PERSIAN_LEXICON.put("خفاش", "xoffaş");
		PERSIAN_LEXICON.put("ماهیگیر", "mahigir");
		PERSIAN_LEXICON.put("لاک‌پشت", "lak-poşt");
		PERSIAN_LEXICON.put("قورباغه", "qurbağe");

		// Colors
		PERSIAN_LEXICON.put("رنگ", "rang");
		PERSIAN_LEXICON.put("رنگ‌شده", "rang-şode");
		PERSIAN_LEXICON.put("سفید", "sefid");
		PERSIAN_LEXICON.put("سیاه", "siyah");
		PERSIAN_LEXICON.put("قرمز", "qermez");
		PERSIAN_LEXICON.put("آبی", "abi");
		PERSIAN_LEXICON.put("سبز", "sabz");
		PERSIAN_LEXICON.put("زرد", "zard");
		PERSIAN_LEXICON.put("نارنجی", "narencî");
		PERSIAN_LEXICON.put("بنفش", "banafş");
		PERSIAN_LEXICON.put("صورتی", "surati");
		PERSIAN_LEXICON.put("خاکستری", "xakestari");
		PERSIAN_LEXICON.put("قهوه‌ای", "qahveyi");
		PERSIAN_LEXICON.put("فیروزه‌ای", "firuzeyi");
		PERSIAN_LEXICON.put("ارغوانی", "arğavani");
		PERSIAN_LEXICON.put("لیمویی", "limuyi");

		// UI & common words
		PERSIAN_LEXICON.put("تنظیمات", "tanzimat");
		PERSIAN_LEXICON.put("بازی", "bazi");
		PERSIAN_LEXICON.put("دنیا", "donya");
		PERSIAN_LEXICON.put("جهان", "cahan");
		PERSIAN_LEXICON.put("خروج", "xoruc");
		PERSIAN_LEXICON.put("ذخیره", "zaxire");
		PERSIAN_LEXICON.put("لغو", "lağv");
		PERSIAN_LEXICON.put("انجام", "ancam");
		PERSIAN_LEXICON.put("شد", "şod");
		PERSIAN_LEXICON.put("بله", "bale");
		PERSIAN_LEXICON.put("خیر", "xeyr");
		PERSIAN_LEXICON.put("نه", "na");
		PERSIAN_LEXICON.put("خاموش", "xamuş");
		PERSIAN_LEXICON.put("صدا", "seda");
		PERSIAN_LEXICON.put("موسیقی", "musiqi");
		PERSIAN_LEXICON.put("زبان", "zaban");
		PERSIAN_LEXICON.put("کنترل‌ها", "kontrol-ha");
		PERSIAN_LEXICON.put("دستیابی", "dastyabi");
		PERSIAN_LEXICON.put("حذف", "hazf");
		PERSIAN_LEXICON.put("ساخت", "saxt");
		PERSIAN_LEXICON.put("چند‌نفره", "çand-nafare");
		PERSIAN_LEXICON.put("چندنفره", "çandnafare");
		PERSIAN_LEXICON.put("تک‌نفره", "tak-nafare");
		PERSIAN_LEXICON.put("تکنفره", "taknafare");
		PERSIAN_LEXICON.put("سرور", "sarvar");
		PERSIAN_LEXICON.put("پوسته", "puste");
		PERSIAN_LEXICON.put("بسته", "baste");
		PERSIAN_LEXICON.put("منابع", "manabe'");
		PERSIAN_LEXICON.put("گرافیک", "gerafik");
		PERSIAN_LEXICON.put("تصویر", "tasvir");
		PERSIAN_LEXICON.put("سریع", "sari'");
		PERSIAN_LEXICON.put("زیبا", "ziba");
		PERSIAN_LEXICON.put("حداقل", "hadaqal");
		PERSIAN_LEXICON.put("حداکثر", "hadaksar");
		PERSIAN_LEXICON.put("متوسط", "motevasset");
		PERSIAN_LEXICON.put("بالا", "bala");
		PERSIAN_LEXICON.put("پایین", "payin");
		PERSIAN_LEXICON.put("چپ", "çap");
		PERSIAN_LEXICON.put("راست", "rast");
		PERSIAN_LEXICON.put("جلو", "celo");
		PERSIAN_LEXICON.put("عقب", "aqab");
		PERSIAN_LEXICON.put("شروع", "şoru'");
		PERSIAN_LEXICON.put("پایان", "payan");
		PERSIAN_LEXICON.put("ادامه", "edame");
		PERSIAN_LEXICON.put("بازگشت", "bazgaşt");
		PERSIAN_LEXICON.put("بستن", "bastan");
		PERSIAN_LEXICON.put("باز", "baz");
		PERSIAN_LEXICON.put("جستجو", "costecu");
		PERSIAN_LEXICON.put("آمار", "amar");
		PERSIAN_LEXICON.put("دسترسی‌پذیری", "dastresi-paziri");
		PERSIAN_LEXICON.put("زیرنویس", "zirnevis");
		PERSIAN_LEXICON.put("گفتگو", "goftegu");
		PERSIAN_LEXICON.put("پیام", "payam");
		PERSIAN_LEXICON.put("خطا", "xata");
		PERSIAN_LEXICON.put("هشدار", "hoşdar");
		PERSIAN_LEXICON.put("کمک", "komak");
		PERSIAN_LEXICON.put("نام", "nam");
		PERSIAN_LEXICON.put("حالت", "halat");
		PERSIAN_LEXICON.put("بقا", "baqa");
		PERSIAN_LEXICON.put("خلاقیت", "xallaqiyat");
		PERSIAN_LEXICON.put("ماجراجویی", "maceracuyi");
		PERSIAN_LEXICON.put("تماشاگر", "tamaşagar");
		PERSIAN_LEXICON.put("دشواری", "doşvari");
		PERSIAN_LEXICON.put("صلح‌آمیز", "solh-amiz");
		PERSIAN_LEXICON.put("آسان", "asan");
		PERSIAN_LEXICON.put("سخت", "saxt");
		PERSIAN_LEXICON.put("کشتن", "koştan");
		PERSIAN_LEXICON.put("مرگ", "marg");
		PERSIAN_LEXICON.put("تولد", "tavallod");
		PERSIAN_LEXICON.put("دوباره", "dobare");
		PERSIAN_LEXICON.put("از", "az");
		PERSIAN_LEXICON.put("به", "be");
		PERSIAN_LEXICON.put("با", "ba");
		PERSIAN_LEXICON.put("و", "o");
		PERSIAN_LEXICON.put("یا", "ya");
		PERSIAN_LEXICON.put("برای", "baraye");
		PERSIAN_LEXICON.put("روی", "ruye");
		PERSIAN_LEXICON.put("زیر", "zire");
		PERSIAN_LEXICON.put("بین", "beyne");
		PERSIAN_LEXICON.put("این", "in");
		PERSIAN_LEXICON.put("آن", "an");
		PERSIAN_LEXICON.put("همه", "hame");
		PERSIAN_LEXICON.put("هیچ", "hiç");
		PERSIAN_LEXICON.put("یک", "yek");
		PERSIAN_LEXICON.put("دو", "do");
		PERSIAN_LEXICON.put("سه", "se");
		PERSIAN_LEXICON.put("را", "ra");
		PERSIAN_LEXICON.put("که", "ke");
		PERSIAN_LEXICON.put("است", "ast");
		PERSIAN_LEXICON.put("نیست", "nist");
		PERSIAN_LEXICON.put("می‌شود", "mi-şavad");
		PERSIAN_LEXICON.put("نمی‌شود", "nemi-şavad");
	}

	private Transliterator() {
	}

	public static boolean supports(String langCode) {
		if (langCode == null || langCode.isEmpty()) {
			return false;
		}
		String lower = langCode.toLowerCase(Locale.ROOT);
		return KNOWN_NON_LATIN_LANGS.contains(lower) || isArmenianLang(lower) || isPersianLang(lower);
	}

	private static boolean isArmenianLang(String langCode) {
		if (langCode == null) {
			return false;
		}
		String c = langCode.toLowerCase(Locale.ROOT);
		return c.equals("hy") || c.startsWith("hy_")
				|| c.equals("hye") || c.startsWith("hye_")
				|| c.equals("hyw") || c.startsWith("hyw_");
	}

	private static boolean isPersianLang(String langCode) {
		if (langCode == null) {
			return false;
		}
		String c = langCode.toLowerCase(Locale.ROOT);
		return c.equals("fa") || c.startsWith("fa_")
				|| c.equals("pes") || c.startsWith("pes_")
				|| c.equals("prs") || c.startsWith("prs_");
	}

	public static boolean containsTransliterableScript(String sample) {
		return ScriptTransliterator.containsTransliterableScript(sample);
	}

	public static String transliterate(String langCode, String input) {
		if (input == null || input.isEmpty()) {
			return "";
		}
		if (isArmenianLang(langCode)) {
			return transliteratePreservingTokens(input, Transliterator::transliterateArmenianSegment);
		}
		if (isPersianLang(langCode)) {
			return transliteratePreservingTokens(input, Transliterator::transliteratePersianSegment);
		}
		if (ScriptTransliterator.containsTransliterableScript(input)) {
			return transliteratePreservingTokens(input, s -> ScriptTransliterator.transliterateAuto(langCode, s));
		}
		return input;
	}

	@FunctionalInterface
	private interface SegmentConverter {
		String convert(String segment);
	}

	private static String transliteratePreservingTokens(String input, SegmentConverter converter) {
		if (input.indexOf('%') < 0 && input.indexOf('§') < 0) {
			return converter.convert(input);
		}
		Matcher matcher = PROTECTED_TOKEN.matcher(input);
		StringBuilder out = new StringBuilder(input.length() + 16);
		int lastEnd = 0;
		while (matcher.find()) {
			if (matcher.start() > lastEnd) {
				out.append(converter.convert(input.substring(lastEnd, matcher.start())));
			}
			out.append(matcher.group(1));
			lastEnd = matcher.end();
		}
		if (lastEnd < input.length()) {
			out.append(converter.convert(input.substring(lastEnd)));
		}
		return out.toString();
	}

	static String transliterateArmenianSegment(String text) {
		StringBuilder out = new StringBuilder(text.length() + 8);
		int len = text.length();
		boolean atWordStart = true;

		for (int i = 0; i < len; i++) {
			char raw = text.charAt(i);
			boolean isUpper = Character.isUpperCase(raw);
			char lower = Character.toLowerCase(raw);

			// Check digraph "ու" (u)
			if (lower == 'ո' && i + 1 < len && Character.toLowerCase(text.charAt(i + 1)) == 'ւ') {
				String u = isUpper ? "U" : "u";
				out.append(u);
				i++;
				atWordStart = false;
				continue;
			}

			String mapped = ARMENIAN_SINGLE.get(lower);
			if (mapped != null) {
				if (atWordStart) {
					if (lower == 'ե') {
						mapped = "ye";
					} else if (lower == 'ո') {
						mapped = "vo";
					} else if (lower == 'և') {
						mapped = "yev";
					}
				}
				if (isUpper && !mapped.isEmpty()) {
					// Capitalize first letter; if next char is also uppercase Armenian letter, uppercase whole digraph
					boolean nextUpper = i + 1 < len && Character.isLetter(text.charAt(i + 1))
							&& Character.isUpperCase(text.charAt(i + 1));
					if (nextUpper) {
						mapped = mapped.toUpperCase(java.util.Locale.ROOT);
					} else {
						mapped = Character.toUpperCase(mapped.charAt(0)) + mapped.substring(1);
					}
				}
				out.append(mapped);
				atWordStart = !isArmenianLetter(lower);
			} else {
				out.append(raw);
				atWordStart = !Character.isLetterOrDigit(raw);
			}
		}

		return out.toString();
	}

	private static boolean isArmenianLetter(char ch) {
		return (ch >= 'ա' && ch <= 'ֆ') || ch == 'և';
	}

	static String transliteratePersianSegment(String text) {
		Matcher matcher = PERSIAN_WORD.matcher(text);
		StringBuilder out = new StringBuilder(text.length() + 8);
		int lastEnd = 0;
		while (matcher.find()) {
			if (matcher.start() > lastEnd) {
				out.append(text, lastEnd, matcher.start());
			}
			String word = matcher.group();
			out.append(transliteratePersianWord(word));
			lastEnd = matcher.end();
		}
		if (lastEnd < text.length()) {
			out.append(text, lastEnd, text.length());
		}
		return out.toString();
	}

	private static String transliteratePersianWord(String word) {
		// Normalize Arabic variants to Persian for lexicon lookup
		String normalized = word
				.replace('ك', 'ک')
				.replace('ي', 'ی')
				.replace('ى', 'ی')
				.replace("\u200D", "");

		String known = PERSIAN_LEXICON.get(normalized);
		if (known != null) {
			return known;
		}

		// Try stripping common Persian plural/enclitic suffix on ZWNJ boundary
		if (normalized.contains("\u200C")) {
			String[] parts = normalized.split("\u200C");
			StringBuilder joined = new StringBuilder();
			for (int i = 0; i < parts.length; i++) {
				if (i > 0) {
					joined.append('-');
				}
				String part = parts[i];
				String pKnown = PERSIAN_LEXICON.get(part);
				if (pKnown != null) {
					joined.append(pKnown);
				} else if (part.equals("ها")) {
					joined.append("ha");
				} else if (part.equals("های")) {
					joined.append("haye");
				} else if (part.equals("هایی")) {
					joined.append("hayi");
				} else if (part.equals("ای")) {
					joined.append("i");
				} else if (part.equals("تر")) {
					joined.append("tar");
				} else if (part.equals("ترین")) {
					joined.append("tarin");
				} else if (part.equals("می")) {
					joined.append("mi");
				} else if (part.equals("نمی")) {
					joined.append("nemi");
				} else if (part.equals("بی")) {
					joined.append("bi");
				} else {
					joined.append(transliteratePersianChars(part));
				}
			}
			return joined.toString();
		}

		return transliteratePersianChars(normalized);
	}

	private static String transliteratePersianChars(String word) {
		StringBuilder out = new StringBuilder(word.length() + 4);
		int len = word.length();
		String lastEmitted = "";

		for (int i = 0; i < len; i++) {
			char ch = word.charAt(i);
			boolean atStart = (i == 0);
			boolean atEnd = (i == len - 1);

			// Shadda doubles previous consonant
			if (ch == '\u0651') {
				if (!lastEmitted.isEmpty()) {
					out.append(lastEmitted);
				}
				continue;
			}

			String mapped;
			if (ch == 'و') {
				if (atStart) {
					mapped = "v";
				} else if (i + 1 < len && isPersianVowelLetter(word.charAt(i + 1))) {
					mapped = "v";
				} else {
					mapped = "u";
				}
			} else if (ch == 'ی' || ch == 'ي') {
				if (atStart) {
					mapped = "y";
				} else if (i > 0 && (word.charAt(i - 1) == 'ا' || word.charAt(i - 1) == 'آ' || word.charAt(i - 1) == 'و')) {
					mapped = "y";
				} else {
					mapped = "i";
				}
			} else if (ch == 'ه' && atEnd && len > 1) {
				mapped = "e";
			} else {
				mapped = PERSIAN_CHAR.get(ch);
			}

			if (mapped != null) {
				out.append(mapped);
				lastEmitted = mapped;
			} else {
				out.append(ch);
				lastEmitted = "";
			}
		}

		return out.toString();
	}

	private static boolean isPersianVowelLetter(char ch) {
		return ch == 'ا' || ch == 'آ' || ch == 'ی' || ch == 'ي' || ch == 'و' || ch == 'أ' || ch == 'إ';
	}
}
