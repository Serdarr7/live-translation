package com.livetranslator.client.lang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Lightweight word, phrase, and word-order template glossary learned automatically from
 * the user's own translations paired with English (en_us), plus user-pinned canonical terms.
 *
 * Designed for Minecraft's repetitive item/block naming patterns
 * (e.g. Oak / Spruce / Birch x Planks / Stairs / Slab / Fence / Sword) in any target word order.
 */
public final class TranslationGlossary {
	public record Suggestion(String text, int matchedWords, int totalWords, boolean exactMatch) {
		public String badge() {
			if (exactMatch) {
				return "exact";
			}
			return matchedWords + "/" + totalWords;
		}
	}

	private record PunctWord(String lead, String core, String trail) {
		String coreLower() {
			return core.toLowerCase(Locale.ROOT);
		}
	}

	private record Template(
			String enPrefix,
			String enSuffix,
			String targetPrefix,
			String targetSuffix,
			boolean slotLowercase,
			int votes
	) {
		int fixedEnWords() {
			return countWords(enPrefix) + countWords(enSuffix);
		}

		int fixedTargetWords() {
			return countWords(targetPrefix) + countWords(targetSuffix);
		}

		int nonStopFixedEnWords() {
			return countNonStopWords(enPrefix) + countNonStopWords(enSuffix);
		}
	}

	private static final class TemplateStats {
		int votes;
		int lowerSlots;
		int upperSlots;
	}

	private record SlotTranslation(String text, int matched, int total, boolean usedPinned) {
	}

	private static final Set<String> STOP_WORDS = Set.of(
			"of", "the", "a", "an", "and", "or", "in", "on", "to", "for", "with", "by", "from", "at"
	);

	private static final long REBUILD_DEBOUNCE_MS = 250L;
	private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

	// User-pinned canonical terms: normalized lowercase English -> canonical target
	private volatile Map<String, String> pinnedMap = Collections.emptyMap();
	// Exact normalized English text -> best target translation (for identical strings across keys)
	private volatile Map<String, String> exactMap = Collections.emptyMap();
	// Lowercase English word or 2-word phrase -> best target token(s)
	private volatile Map<String, String> termMap = Collections.emptyMap();
	// English template key (e.g. "* planks", "block of *") -> learned target template
	private volatile Map<String, Template> templateMap = Collections.emptyMap();
	private volatile int learnedTerms = 0;
	private volatile int learnedTemplates = 0;
	private final AtomicInteger version = new AtomicInteger(0);

	private final Object scheduleLock = new Object();
	private final ScheduledExecutorService rebuildExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread t = new Thread(r, "livetranslator-glossary");
		t.setDaemon(true);
		return t;
	});
	private ScheduledFuture<?> pendingRebuild;
	private volatile boolean shutdownRequested = false;

	public int getLearnedTermCount() {
		return learnedTerms;
	}

	public int getLearnedTemplateCount() {
		return learnedTemplates;
	}

	public int getPinnedTermCount() {
		return pinnedMap.size();
	}

	public int getVersion() {
		return version.get();
	}

	/**
	 * Immediately updates user-pinned glossary terms (taking priority over automatic votes).
	 */
	public synchronized void setPinnedTerms(Map<String, String> pinnedTerms) {
		this.pinnedMap = normalizePinnedMap(pinnedTerms);
		this.version.incrementAndGet();
	}

	private static Map<String, String> normalizePinnedMap(Map<String, String> pinnedTerms) {
		if (pinnedTerms == null || pinnedTerms.isEmpty()) {
			return Collections.emptyMap();
		}
		Map<String, String> normalized = new HashMap<>(pinnedTerms.size());
		for (Map.Entry<String, String> entry : pinnedTerms.entrySet()) {
			String src = entry.getKey();
			String dst = entry.getValue();
			if (src == null || src.isBlank() || dst == null || dst.isBlank()) {
				continue;
			}
			String cleanSrc = normalizeSpaces(src).toLowerCase(Locale.ROOT);
			String cleanDst = normalizeSpaces(dst);
			if (!cleanSrc.isEmpty() && !cleanDst.isEmpty()) {
				normalized.put(cleanSrc, cleanDst);
			}
		}
		return normalized.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(normalized);
	}

	/**
	 * Schedules a debounced glossary rebuild on a single background thread so rapid edits never stall the UI.
	 */
	public void rebuildAsync(ReferenceLanguageManager refs, TranslationPackManager pack) {
		if (refs == null || pack == null || shutdownRequested) {
			return;
		}
		synchronized (scheduleLock) {
			if (shutdownRequested) {
				return;
			}
			if (pendingRebuild != null && !pendingRebuild.isDone()) {
				pendingRebuild.cancel(false);
			}
			pendingRebuild = rebuildExecutor.schedule(() -> {
				if (!shutdownRequested) {
					rebuild(refs, pack);
				}
			}, REBUILD_DEBOUNCE_MS, TimeUnit.MILLISECONDS);
		}
	}

	public void shutdown() {
		shutdownRequested = true;
		synchronized (scheduleLock) {
			if (pendingRebuild != null) {
				pendingRebuild.cancel(false);
				pendingRebuild = null;
			}
		}
		rebuildExecutor.shutdownNow();
	}

	public synchronized void rebuild(ReferenceLanguageManager refs, TranslationPackManager pack) {
		if (refs == null || pack == null) {
			return;
		}
		this.pinnedMap = normalizePinnedMap(pack.getPinnedTerms());
		rebuildInternal(key -> refs.getRaw("en_us", key), pack.all());
	}

	public synchronized void rebuild(Map<String, String> englishByKey, Map<String, String> translationsByKey) {
		if (englishByKey == null || translationsByKey == null) {
			return;
		}
		rebuildInternal(key -> englishByKey.getOrDefault(key, ""), translationsByKey);
	}

	public synchronized void rebuild(Map<String, String> englishByKey,
									 Map<String, String> translationsByKey,
									 Map<String, String> pinnedTerms) {
		if (englishByKey == null || translationsByKey == null) {
			return;
		}
		this.pinnedMap = normalizePinnedMap(pinnedTerms);
		rebuildInternal(key -> englishByKey.getOrDefault(key, ""), translationsByKey);
	}

	private void rebuildInternal(Function<String, String> englishLookup, Map<String, String> translationsByKey) {
		Map<String, Map<String, Integer>> exactVotes = new HashMap<>();
		Map<String, Map<String, Integer>> termVotes = new HashMap<>();
		Map<String, Map<String, TemplateStats>> templateVotes = new HashMap<>();
		List<String[]> shortEntries = new ArrayList<>(); // [en, target]

		// Sort keys deterministically so bucket caps and pair order are reproducible across JVM runs
		List<String> sortedKeys = new ArrayList<>(translationsByKey.keySet());
		Collections.sort(sortedKeys);

		for (String key : sortedKeys) {
			String target = translationsByKey.get(key);
			if (target == null || target.isBlank()) {
				continue;
			}
			String en = englishLookup.apply(key);
			if (en == null || en.isBlank() || en.contains("%") || en.contains("\n")) {
				continue;
			}

			String enClean = normalizeSpaces(en);
			String enLower = enClean.toLowerCase(Locale.ROOT);
			String targetClean = normalizeSpaces(target);

			addVote(exactVotes, enLower, targetClean, 1);

			// Strip matching outer punctuation (e.g. "Options:" -> "Ayarlar:", "(Stone)" -> "(Taş)")
			String[] stripped = stripMatchingOuterPunct(enClean, targetClean);
			String enInner = stripped[0];
			String targetInner = stripped[1];
			String enInnerLower = enInner.toLowerCase(Locale.ROOT);

			if (!enInnerLower.equals(enLower) && !enInnerLower.isEmpty() && !targetInner.isEmpty()) {
				addVote(exactVotes, enInnerLower, targetInner, 1);
			}

			String[] enWords = splitWords(enInnerLower);
			String[] targetWords = splitWords(targetInner);
			if (enWords.length == 0 || targetWords.length == 0) {
				continue;
			}

			if (enWords.length == 1) {
				String core = splitOuterPunct(enWords[0]).coreLower();
				if (!core.isEmpty() && !STOP_WORDS.contains(core)) {
					String targetCore = targetWords.length == 1
							? stripMatchingOuterPunct(enWords[0], targetWords[0])[1]
							: targetInner;
					if (!targetCore.isEmpty()) {
						addVote(termVotes, core, targetCore, 5);
					}
				}
			} else if (enWords.length == 2 && targetWords.length <= 5) {
				if (!hasBreakingPunct(enWords)) {
					addVote(termVotes, enInnerLower, targetInner, 2);
					shortEntries.add(new String[]{enInner, targetInner});
				}
			} else if (enWords.length <= 4 && targetWords.length <= 6) {
				if (!hasBreakingPunct(enWords)) {
					shortEntries.add(new String[]{enInner, targetInner});
				}
			}
		}

		learnFromPairs(shortEntries, termVotes, templateVotes);
		Map<String, Template> newTemplates = resolveTemplateWinners(templateVotes);
		learnFromSharedWords(shortEntries, newTemplates, termVotes);

		Map<String, String> newExact = resolveWinners(exactVotes);
		Map<String, String> newTerms = resolveWinners(termVotes);

		this.exactMap = newExact;
		this.termMap = newTerms;
		this.templateMap = newTemplates;
		this.learnedTerms = newTerms.size();
		this.learnedTemplates = newTemplates.size();
		this.version.incrementAndGet();
	}

	private static void learnFromPairs(List<String[]> entries,
									   Map<String, Map<String, Integer>> termVotes,
									   Map<String, Map<String, TemplateStats>> templateVotes) {
		Map<String, List<String[][]>> byFirst = new HashMap<>();
		Map<String, List<String[][]>> byLast = new HashMap<>();
		Set<String> seenPairs = new HashSet<>();

		for (String[] pair : entries) {
			String enLower = pair[0].toLowerCase(Locale.ROOT);
			if (!seenPairs.add(enLower + "\u0000" + pair[1])) {
				continue;
			}
			String[] rawEw = splitWords(enLower);
			String[] dw = splitWords(pair[1]);
			if (rawEw.length < 2 || dw.length < 2) {
				continue;
			}
			String[] ew = new String[rawEw.length];
			for (int i = 0; i < rawEw.length; i++) {
				ew[i] = splitOuterPunct(rawEw[i]).coreLower();
			}
			String[][] tokenized = new String[][]{ew, dw};
			byFirst.computeIfAbsent(ew[0], ignored -> new ArrayList<>()).add(tokenized);
			byLast.computeIfAbsent(ew[ew.length - 1], ignored -> new ArrayList<>()).add(tokenized);
		}

		extractFromGroups(byFirst, termVotes, templateVotes);
		extractFromGroups(byLast, termVotes, templateVotes);
	}

	private static void extractFromGroups(Map<String, List<String[][]>> groups,
										  Map<String, Map<String, Integer>> termVotes,
										  Map<String, Map<String, TemplateStats>> templateVotes) {
		for (List<String[][]> group : groups.values()) {
			int n = Math.min(group.size(), 40);
			if (n < 2) {
				continue;
			}
			for (int i = 0; i < n; i++) {
				String[] ew1 = group.get(i)[0];
				String[] dw1 = group.get(i)[1];
				for (int j = i + 1; j < n; j++) {
					String[] ew2 = group.get(j)[0];
					String[] dw2 = group.get(j)[1];

					int minEn = Math.min(ew1.length, ew2.length);
					int enPre = 0;
					while (enPre < minEn - 1 && ew1[enPre].equals(ew2[enPre])) {
						enPre++;
					}
					int enSuf = 0;
					while (enSuf < minEn - enPre - 1
							&& ew1[ew1.length - 1 - enSuf].equals(ew2[ew2.length - 1 - enSuf])) {
						enSuf++;
					}
					if (enPre + enSuf < 1) {
						continue;
					}
					int enRem1 = ew1.length - enPre - enSuf;
					int enRem2 = ew2.length - enPre - enSuf;
					if (enRem1 < 1 || enRem1 > 2 || enRem2 < 1 || enRem2 > 2) {
						continue;
					}

					String enSlot1 = joinSlice(ew1, enPre, ew1.length - enSuf);
					String enSlot2 = joinSlice(ew2, enPre, ew2.length - enSuf);
					if (enSlot1.isEmpty() || enSlot2.isEmpty() || enSlot1.equals(enSlot2)) {
						continue;
					}
					if ((enRem1 == 1 && STOP_WORDS.contains(enSlot1))
							|| (enRem2 == 1 && STOP_WORDS.contains(enSlot2))) {
						continue;
					}

					int minDw = Math.min(dw1.length, dw2.length);
					int dwPre = 0;
					while (dwPre < minDw - 1 && dw1[dwPre].equalsIgnoreCase(dw2[dwPre])) {
						dwPre++;
					}
					int dwSuf = 0;
					while (dwSuf < minDw - dwPre - 1
							&& dw1[dw1.length - 1 - dwSuf].equalsIgnoreCase(dw2[dw2.length - 1 - dwSuf])) {
						dwSuf++;
					}
					if (dwPre + dwSuf < 1) {
						continue;
					}
					int dwRem1 = dw1.length - dwPre - dwSuf;
					int dwRem2 = dw2.length - dwPre - dwSuf;
					if (dwRem1 < 1 || dwRem1 > 3 || dwRem2 < 1 || dwRem2 > 3) {
						continue;
					}

					String dwSlot1 = joinSlice(dw1, dwPre, dw1.length - dwSuf);
					String dwSlot2 = joinSlice(dw2, dwPre, dw2.length - dwSuf);
					if (dwSlot1.isEmpty() || dwSlot2.isEmpty() || dwSlot1.equalsIgnoreCase(dwSlot2)) {
						continue;
					}

					// Record learned word-order template
					String enPrefix = joinSlice(ew1, 0, enPre);
					String enSuffix = joinSlice(ew1, ew1.length - enSuf, ew1.length);
					String targetPrefix = joinSlice(dw1, 0, dwPre);
					String targetSuffix = joinSlice(dw1, dw1.length - dwSuf, dw1.length);
					String tmplKey = makeTemplateKey(enPrefix, enSuffix);
					String targetPattern = targetPrefix + "\u0000" + targetSuffix;
					int tmplWeight = (enRem1 == 1 && enRem2 == 1 && dwRem1 == 1 && dwRem2 == 1) ? 2 : 1;
					addTemplateVote(templateVotes, tmplKey, targetPattern, tmplWeight, dwSlot1, dwSlot2);

					// Record learned term translations (avoid polluting 1-word terms with multi-word preposition frames)
					if (enRem1 == 1 && enRem2 == 1 && dwRem1 == 1 && dwRem2 == 1) {
						addVote(termVotes, enSlot1, dwSlot1, 2);
						addVote(termVotes, enSlot2, dwSlot2, 2);
					} else if (dwRem1 <= enRem1 && dwRem2 <= enRem2) {
						addVote(termVotes, enSlot1, dwSlot1, 1);
						addVote(termVotes, enSlot2, dwSlot2, 1);
					}
				}
			}
		}
	}

	private record AlignedEntry(Set<String> enContentWords, List<String> targetWords) {
	}

	/**
	 * Cross-position word & stem alignment pass: compares translated entries that share a single
	 * English content word regardless of position (e.g. "Gold Ore" -> "Cewherê Zerrn" and
	 * "Block of Raw Gold" -> "Blokê Zerrndo Xam"), matching exact target words or inflected stems.
	 */
	private static void learnFromSharedWords(List<String[]> entries,
											 Map<String, Template> templates,
											 Map<String, Map<String, Integer>> termVotes) {
		if (entries.size() < 2) {
			return;
		}
		Map<String, List<AlignedEntry>> byWord = new HashMap<>();
		Set<String> seen = new HashSet<>();

		for (String[] pair : entries) {
			String enLower = pair[0].toLowerCase(Locale.ROOT);
			if (!seen.add(enLower + "\u0000" + pair[1])) {
				continue;
			}
			String[] rawEw = splitWords(enLower);
			String[] dw = splitWords(pair[1]);
			if (rawEw.length < 2 || dw.length == 0) {
				continue;
			}
			String[] ew = new String[rawEw.length];
			Set<String> enContent = new HashSet<>();
			for (int i = 0; i < rawEw.length; i++) {
				String core = splitOuterPunct(rawEw[i]).coreLower();
				ew[i] = core;
				if (!core.isEmpty() && !STOP_WORDS.contains(core)) {
					enContent.add(core);
				}
			}
			if (enContent.isEmpty()) {
				continue;
			}

			List<String> targetCandidates = stripMatchingTemplateFrame(ew, dw, templates);
			if (targetCandidates.isEmpty()) {
				continue;
			}
			AlignedEntry aligned = new AlignedEntry(enContent, targetCandidates);
			for (String w : enContent) {
				byWord.computeIfAbsent(w, ignored -> new ArrayList<>()).add(aligned);
			}
		}

		for (Map.Entry<String, List<AlignedEntry>> bucket : byWord.entrySet()) {
			String word = bucket.getKey();
			List<AlignedEntry> list = bucket.getValue();
			int n = Math.min(list.size(), 25);
			if (n < 2) {
				continue;
			}
			for (int i = 0; i < n; i++) {
				AlignedEntry e1 = list.get(i);
				for (int j = i + 1; j < n; j++) {
					AlignedEntry e2 = list.get(j);
					if (countSharedWords(e1.enContentWords(), e2.enContentWords()) != 1) {
						continue;
					}
					String matched = findUniqueTargetMatch(e1.targetWords(), e2.targetWords());
					if (matched != null) {
						addVote(termVotes, word, matched, 2);
						continue;
					}
					String stem = findUniqueStemMatch(e1.targetWords(), e2.targetWords());
					if (stem != null) {
						addVote(termVotes, word, stem, 1);
					}
				}
			}
		}
	}

	private static List<String> stripMatchingTemplateFrame(String[] ew, String[] dw, Map<String, Template> templates) {
		int len = ew.length;
		if (!templates.isEmpty() && len >= 2) {
			for (int pLen = 0; pLen < len; pLen++) {
				for (int sLen = 0; sLen < len - pLen; sLen++) {
					if (pLen + sLen < 1) {
						continue;
					}
					String key = makeTemplateKey(joinSlice(ew, 0, pLen), joinSlice(ew, len - sLen, len));
					Template tmpl = templates.get(key);
					if (tmpl == null) {
						continue;
					}
					String[] tPre = splitWords(tmpl.targetPrefix());
					String[] tSuf = splitWords(tmpl.targetSuffix());
					if (tPre.length + tSuf.length < dw.length && matchesTargetFrame(dw, tPre, tSuf)) {
						List<String> stripped = new ArrayList<>(dw.length - tPre.length - tSuf.length);
						for (int k = tPre.length; k < dw.length - tSuf.length; k++) {
							String core = splitOuterPunct(dw[k]).core();
							if (!core.isEmpty()) {
								stripped.add(core);
							}
						}
						if (!stripped.isEmpty()) {
							return stripped;
						}
					}
				}
			}
		}
		List<String> all = new ArrayList<>(dw.length);
		for (String w : dw) {
			String core = splitOuterPunct(w).core();
			if (!core.isEmpty()) {
				all.add(core);
			}
		}
		return all;
	}

	private static boolean matchesTargetFrame(String[] dw, String[] tPre, String[] tSuf) {
		for (int i = 0; i < tPre.length; i++) {
			if (!dw[i].equalsIgnoreCase(tPre[i])) {
				return false;
			}
		}
		for (int i = 0; i < tSuf.length; i++) {
			if (!dw[dw.length - tSuf.length + i].equalsIgnoreCase(tSuf[i])) {
				return false;
			}
		}
		return true;
	}

	private static int countSharedWords(Set<String> a, Set<String> b) {
		int shared = 0;
		for (String w : a) {
			if (b.contains(w)) {
				shared++;
				if (shared > 1) {
					return shared;
				}
			}
		}
		return shared;
	}

	private static String findUniqueTargetMatch(List<String> t1, List<String> t2) {
		String match = null;
		for (String w1 : t1) {
			for (String w2 : t2) {
				if (w1.equalsIgnoreCase(w2)) {
					if (match != null && !match.equalsIgnoreCase(w1)) {
						return null;
					}
					match = w1;
				}
			}
		}
		return match;
	}

	private static String findUniqueStemMatch(List<String> t1, List<String> t2) {
		String bestStem = null;
		for (String w1 : t1) {
			for (String w2 : t2) {
				if (isStemMatch(w1, w2)) {
					String shorter = w1.length() <= w2.length() ? w1 : w2;
					if (bestStem != null && !bestStem.equalsIgnoreCase(shorter)) {
						return null;
					}
					bestStem = shorter;
				}
			}
		}
		return bestStem;
	}

	private static boolean isStemMatch(String a, String b) {
		int minLen = Math.min(a.length(), b.length());
		int maxLen = Math.max(a.length(), b.length());
		if (minLen < 3) {
			return false;
		}
		int lcp = 0;
		while (lcp < minLen && Character.toLowerCase(a.charAt(lcp)) == Character.toLowerCase(b.charAt(lcp))) {
			lcp++;
		}
		if (lcp >= 4 && lcp >= (minLen * 3 + 3) / 4 && (maxLen - lcp) <= 4) {
			return true;
		}
		return lcp == minLen && (maxLen - minLen) <= 3;
	}

	private static void addTemplateVote(Map<String, Map<String, TemplateStats>> templateVotes,
										String tmplKey, String targetPattern, int weight,
										String sampleSlot1, String sampleSlot2) {
		TemplateStats stats = templateVotes
				.computeIfAbsent(tmplKey, ignored -> new HashMap<>())
				.computeIfAbsent(targetPattern, ignored -> new TemplateStats());
		stats.votes += weight;
		recordSlotCase(stats, sampleSlot1);
		recordSlotCase(stats, sampleSlot2);
	}

	private static void recordSlotCase(TemplateStats stats, String sampleSlot) {
		if (sampleSlot == null || sampleSlot.isEmpty()) {
			return;
		}
		char first = sampleSlot.charAt(0);
		if (Character.isLowerCase(first)) {
			stats.lowerSlots++;
		} else if (Character.isUpperCase(first)) {
			stats.upperSlots++;
		}
	}

	private static Map<String, Template> resolveTemplateWinners(Map<String, Map<String, TemplateStats>> templateVotes) {
		Map<String, Template> out = new HashMap<>(templateVotes.size());
		for (Map.Entry<String, Map<String, TemplateStats>> entry : templateVotes.entrySet()) {
			String tmplKey = entry.getKey();
			String bestPattern = null;
			TemplateStats bestStats = null;
			int bestScore = -1;
			for (Map.Entry<String, TemplateStats> cand : entry.getValue().entrySet()) {
				TemplateStats st = cand.getValue();
				if (st.votes > bestScore
						|| (st.votes == bestScore && bestPattern != null && cand.getKey().compareTo(bestPattern) < 0)) {
					bestScore = st.votes;
					bestPattern = cand.getKey();
					bestStats = st;
				}
			}
			if (bestPattern == null || bestStats == null) {
				continue;
			}
			int sep = bestPattern.indexOf('\u0000');
			if (sep < 0) {
				continue;
			}
			String targetPrefix = bestPattern.substring(0, sep);
			String targetSuffix = bestPattern.substring(sep + 1);
			if (targetPrefix.isEmpty() && targetSuffix.isEmpty()) {
				continue;
			}
			String[] enParts = splitTemplateKey(tmplKey);
			boolean slotLowercase = bestStats.lowerSlots > bestStats.upperSlots;
			out.put(tmplKey, new Template(enParts[0], enParts[1], targetPrefix, targetSuffix,
					slotLowercase, bestStats.votes));
		}
		return out;
	}

	/**
	 * Generates a suggested draft for the given English text.
	 * Returns null if nothing meaningful matched or it already matches {@code currentTarget}.
	 */
	public Suggestion suggest(String enText, String currentTarget) {
		if (enText == null || enText.isBlank() || enText.contains("%") || enText.contains("\n")) {
			return null;
		}
		String enClean = normalizeSpaces(enText);
		String enLower = enClean.toLowerCase(Locale.ROOT);
		String cur = currentTarget == null ? "" : currentTarget.trim();

		Map<String, String> pinned = this.pinnedMap;
		Map<String, String> exacts = this.exactMap;
		Map<String, String> terms = this.termMap;
		Map<String, Template> templates = this.templateMap;

		PunctWord outer = splitOuterPunct(enClean);
		String inner = outer.core();
		String innerLower = inner.toLowerCase(Locale.ROOT);
		boolean hasOuterPunct = !outer.lead().isEmpty() || !outer.trail().isEmpty();

		// 1. Pinned exact match always takes highest priority
		String pinnedExact = pinned.get(enLower);
		if (pinnedExact != null && !pinnedExact.isEmpty()) {
			return finishIfNovel(pinnedExact, enClean, cur, 1, 1, true);
		}
		if (hasOuterPunct) {
			String pinnedInner = pinned.get(innerLower);
			if (pinnedInner != null && !pinnedInner.isEmpty()) {
				String wrapped = outer.lead() + pinnedInner + outer.trail();
				return finishIfNovel(wrapped, enClean, cur, 1, 1, true);
			}
		}

		// 2. Learned exact match (unless overridden by a conflicting pinned term)
		String exact = exacts.get(enLower);
		if (exact != null && !exact.isEmpty() && !hasPinnedConflict(inner, exact, pinned)) {
			Suggestion res = finishIfNovel(exact, enClean, cur, 1, 1, true);
			if (res != null) {
				return res;
			}
			if (exact.equalsIgnoreCase(cur)) {
				return null;
			}
		}
		if (hasOuterPunct) {
			String exactInner = exacts.get(innerLower);
			if (exactInner != null && !exactInner.isEmpty() && !hasPinnedConflict(inner, exactInner, pinned)) {
				String wrapped = outer.lead() + exactInner + outer.trail();
				Suggestion res = finishIfNovel(wrapped, enClean, cur, 1, 1, true);
				if (res != null) {
					return res;
				}
				if (wrapped.equalsIgnoreCase(cur)) {
					return null;
				}
			}
		}

		String[] words = splitWords(inner);
		if (words.length == 0 || words.length > 6) {
			return null;
		}
		PunctWord[] tokens = new PunctWord[words.length];
		for (int i = 0; i < words.length; i++) {
			tokens[i] = splitOuterPunct(words[i]);
		}

		// 3. Template matching (preserves target language grammar / word order)
		Suggestion templateSuggestion = null;
		if (words.length >= 2 && !templates.isEmpty() && !hasBreakingPunct(words)) {
			templateSuggestion = suggestFromTemplates(tokens, outer, inner, enClean, cur, templates, pinned, terms, exacts);
		}

		// 4. Word & phrase composition (with punctuation preservation and pinned term priority)
		Suggestion composedSuggestion = suggestWordByWord(tokens, outer, inner, enClean, cur, pinned, terms);

		if (templateSuggestion != null && composedSuggestion != null) {
			if (templateSuggestion.exactMatch()) {
				return templateSuggestion;
			}
			if (composedSuggestion.matchedWords() > templateSuggestion.matchedWords()) {
				return composedSuggestion;
			}
			return templateSuggestion;
		}
		return templateSuggestion != null ? templateSuggestion : composedSuggestion;
	}

	private Suggestion suggestFromTemplates(PunctWord[] tokens, PunctWord outer, String inner,
											String enClean, String cur,
											Map<String, Template> templates,
											Map<String, String> pinned,
											Map<String, String> terms,
											Map<String, String> exacts) {
		int len = tokens.length;
		String[] lowerCores = new String[len];
		for (int i = 0; i < len; i++) {
			lowerCores[i] = tokens[i].coreLower();
		}

		Suggestion best = null;
		int bestScore = Integer.MIN_VALUE;

		for (int pLen = 0; pLen < len; pLen++) {
			for (int sLen = 0; sLen < len - pLen; sLen++) {
				if (pLen + sLen < 1) {
					continue;
				}
				int slotLen = len - pLen - sLen;
				if (slotLen < 1 || slotLen > 3) {
					continue;
				}
				String enPrefix = joinSlice(lowerCores, 0, pLen);
				String enSuffix = joinSlice(lowerCores, len - sLen, len);
				Template tmpl = templates.get(makeTemplateKey(enPrefix, enSuffix));
				if (tmpl == null) {
					continue;
				}

				PunctWord[] slotTokens = new PunctWord[slotLen];
				System.arraycopy(tokens, pLen, slotTokens, 0, slotLen);
				SlotTranslation slotTr = translateSlot(slotTokens, pinned, terms, exacts);

				String slotText = slotTr.text();
				if (slotTr.matched() > 0 && tmpl.slotLowercase() && !tmpl.targetPrefix().isEmpty()
						&& !slotTr.usedPinned() && !isAcronym(slotText)) {
					slotText = lowercaseFirst(slotText);
				}

				StringBuilder sb = new StringBuilder();
				if (!tmpl.targetPrefix().isEmpty()) {
					sb.append(tmpl.targetPrefix()).append(' ');
				}
				sb.append(slotText);
				if (!tmpl.targetSuffix().isEmpty()) {
					sb.append(' ').append(tmpl.targetSuffix());
				}

				String body = sb.toString().trim();
				if (tmpl.targetPrefix().isEmpty() && !body.isEmpty() && Character.isUpperCase(inner.charAt(0))
						&& !slotTr.usedPinned()) {
					body = uppercaseFirst(body);
				}
				String candidate = outer.lead() + body + outer.trail();
				if (candidate.equalsIgnoreCase(enClean) || candidate.equalsIgnoreCase(cur)) {
					continue;
				}

				int fixedNonStop = Math.max(1, tmpl.nonStopFixedEnWords());
				int matched = fixedNonStop + slotTr.matched();
				int total = fixedNonStop + slotTr.total();
				boolean exactMatch = (matched == total);

				int score = (exactMatch ? 10000 : 0)
						+ (matched * 400)
						+ (slotTr.usedPinned() ? 250 : 0)
						+ (slotTr.matched() * 150)
						+ (tmpl.fixedEnWords() * 80)
						+ (tmpl.fixedTargetWords() * 30)
						+ Math.min(tmpl.votes(), 20);

				if (score > bestScore) {
					bestScore = score;
					best = new Suggestion(candidate, matched, total, exactMatch);
				}
			}
		}

		return best;
	}

	private SlotTranslation translateSlot(PunctWord[] slotTokens,
										  Map<String, String> pinned,
										  Map<String, String> terms,
										  Map<String, String> exacts) {
		if (slotTokens.length == 1) {
			PunctWord tok = slotTokens[0];
			String key = tok.coreLower();
			String pinHit = pinned.get(key);
			if (pinHit != null) {
				return new SlotTranslation(tok.lead() + pinHit + tok.trail(), 1, 1, true);
			}
			String termHit = terms.get(key);
			if (termHit != null) {
				return new SlotTranslation(tok.lead() + termHit + tok.trail(), 1, 1, false);
			}
			String exactHit = exacts.get(key);
			if (exactHit != null) {
				return new SlotTranslation(tok.lead() + exactHit + tok.trail(), 1, 1, false);
			}
			int total = STOP_WORDS.contains(key) ? 0 : 1;
			return new SlotTranslation(tok.lead() + tok.core() + tok.trail(), 0, total, false);
		}

		// Multi-word slot: check full slot in pinned / terms / exacts first
		if (canMergeRange(slotTokens, 0, slotTokens.length)) {
			String fullKey = joinCoreLower(slotTokens, 0, slotTokens.length);
			String lead = slotTokens[0].lead();
			String trail = slotTokens[slotTokens.length - 1].trail();
			String pinHit = pinned.get(fullKey);
			if (pinHit != null) {
				return new SlotTranslation(lead + pinHit + trail, slotTokens.length, slotTokens.length, true);
			}
			String termHit = terms.get(fullKey);
			if (termHit != null && !hasPinnedConflictInTokens(slotTokens, termHit, pinned)) {
				return new SlotTranslation(lead + termHit + trail, slotTokens.length, slotTokens.length, false);
			}
			String exactHit = exacts.get(fullKey);
			if (exactHit != null && !hasPinnedConflictInTokens(slotTokens, exactHit, pinned)) {
				return new SlotTranslation(lead + exactHit + trail, slotTokens.length, slotTokens.length, false);
			}
		}

		List<String> out = new ArrayList<>(slotTokens.length);
		int matched = 0;
		int total = 0;
		boolean usedPinned = false;
		int i = 0;
		while (i < slotTokens.length) {
			if (i + 1 < slotTokens.length && canMergeRange(slotTokens, i, i + 2)) {
				String two = slotTokens[i].coreLower() + " " + slotTokens[i + 1].coreLower();
				String pinTwo = pinned.get(two);
				if (pinTwo != null) {
					out.add(slotTokens[i].lead() + pinTwo + slotTokens[i + 1].trail());
					matched += 2;
					total += 2;
					usedPinned = true;
					i += 2;
					continue;
				}
				String termTwo = terms.get(two);
				if (termTwo != null && !hasPinnedConflictInSlice(slotTokens, i, i + 2, termTwo, pinned)) {
					out.add(slotTokens[i].lead() + termTwo + slotTokens[i + 1].trail());
					matched += 2;
					total += 2;
					i += 2;
					continue;
				}
			}

			PunctWord tok = slotTokens[i];
			String wLower = tok.coreLower();
			String pinHit = pinned.get(wLower);
			if (pinHit != null) {
				out.add(tok.lead() + pinHit + tok.trail());
				matched++;
				total++;
				usedPinned = true;
			} else {
				String termHit = terms.get(wLower);
				if (termHit != null) {
					out.add(tok.lead() + termHit + tok.trail());
					matched++;
					total++;
				} else {
					out.add(tok.lead() + tok.core() + tok.trail());
					if (!STOP_WORDS.contains(wLower)) {
						total++;
					}
				}
			}
			i++;
		}
		return new SlotTranslation(String.join(" ", out), matched, total, usedPinned);
	}

	private Suggestion suggestWordByWord(PunctWord[] tokens, PunctWord outer, String inner,
										 String enClean, String cur,
										 Map<String, String> pinned,
										 Map<String, String> terms) {
		List<String> out = new ArrayList<>(tokens.length);
		int matched = 0;
		int total = 0;
		boolean firstTokenPinned = false;

		int i = 0;
		while (i < tokens.length) {
			if (i + 2 < tokens.length && canMergeRange(tokens, i, i + 3)) {
				String three = joinCoreLower(tokens, i, i + 3);
				String pinThree = pinned.get(three);
				if (pinThree != null) {
					if (i == 0) {
						firstTokenPinned = true;
					}
					out.add(tokens[i].lead() + pinThree + tokens[i + 2].trail());
					matched += 3;
					total += 3;
					i += 3;
					continue;
				}
			}

			if (i + 1 < tokens.length && canMergeRange(tokens, i, i + 2)) {
				String two = tokens[i].coreLower() + " " + tokens[i + 1].coreLower();
				String pinTwo = pinned.get(two);
				if (pinTwo != null) {
					if (i == 0) {
						firstTokenPinned = true;
					}
					out.add(tokens[i].lead() + pinTwo + tokens[i + 1].trail());
					matched += 2;
					total += 2;
					i += 2;
					continue;
				}
				String phraseHit = terms.get(two);
				if (phraseHit != null && !hasPinnedConflictInSlice(tokens, i, i + 2, phraseHit, pinned)) {
					out.add(tokens[i].lead() + phraseHit + tokens[i + 1].trail());
					matched += 2;
					total += 2;
					i += 2;
					continue;
				}
			}

			PunctWord tok = tokens[i];
			String wLower = tok.coreLower();
			String pinHit = pinned.get(wLower);
			if (pinHit != null) {
				if (i == 0) {
					firstTokenPinned = true;
				}
				out.add(tok.lead() + pinHit + tok.trail());
				matched++;
				total++;
			} else {
				String hit = terms.get(wLower);
				if (hit != null) {
					out.add(tok.lead() + hit + tok.trail());
					matched++;
					total++;
				} else {
					out.add(tok.lead() + tok.core() + tok.trail());
					if (!STOP_WORDS.contains(wLower)) {
						total++;
					}
				}
			}
			i++;
		}

		if (matched == 0 || total == 0) {
			return null;
		}

		String body = String.join(" ", out);
		if (!body.isEmpty() && !firstTokenPinned && Character.isUpperCase(inner.charAt(0))) {
			body = uppercaseFirst(body);
		}
		String candidate = outer.lead() + body + outer.trail();
		return finishIfNovel(candidate, enClean, cur, matched, total, matched == total);
	}

	private static Suggestion finishIfNovel(String candidate, String enClean, String cur,
											int matched, int total, boolean exactMatch) {
		if (candidate == null || candidate.isEmpty()
				|| candidate.equalsIgnoreCase(enClean)
				|| candidate.equalsIgnoreCase(cur)) {
			return null;
		}
		return new Suggestion(candidate, matched, total, exactMatch);
	}

	private static boolean hasPinnedConflict(String inner, String candidateTarget, Map<String, String> pinned) {
		if (pinned.isEmpty() || inner == null || inner.isEmpty() || candidateTarget == null) {
			return false;
		}
		String[] words = splitWords(inner);
		PunctWord[] tokens = new PunctWord[words.length];
		for (int i = 0; i < words.length; i++) {
			tokens[i] = splitOuterPunct(words[i]);
		}
		return hasPinnedConflictInTokens(tokens, candidateTarget, pinned);
	}

	private static boolean hasPinnedConflictInTokens(PunctWord[] tokens, String candidateTarget, Map<String, String> pinned) {
		return hasPinnedConflictInSlice(tokens, 0, tokens.length, candidateTarget, pinned);
	}

	private static boolean hasPinnedConflictInSlice(PunctWord[] tokens, int start, int end,
													String candidateTarget, Map<String, String> pinned) {
		if (pinned.isEmpty() || candidateTarget == null) {
			return false;
		}
		String candLower = candidateTarget.toLowerCase(Locale.ROOT);
		for (int i = start; i < end; i++) {
			String p1 = pinned.get(tokens[i].coreLower());
			if (p1 != null && !candLower.contains(p1.toLowerCase(Locale.ROOT))) {
				return true;
			}
			if (i + 1 < end && canMergeRange(tokens, i, i + 2)) {
				String p2 = pinned.get(tokens[i].coreLower() + " " + tokens[i + 1].coreLower());
				if (p2 != null && !candLower.contains(p2.toLowerCase(Locale.ROOT))) {
					return true;
				}
			}
			if (i + 2 < end && canMergeRange(tokens, i, i + 3)) {
				String p3 = pinned.get(joinCoreLower(tokens, i, i + 3));
				if (p3 != null && !candLower.contains(p3.toLowerCase(Locale.ROOT))) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean canMergeRange(PunctWord[] tokens, int start, int end) {
		for (int i = start; i < end; i++) {
			if (i > start && !tokens[i].lead().isEmpty()) {
				return false;
			}
			if (i < end - 1 && !tokens[i].trail().isEmpty()) {
				return false;
			}
		}
		return true;
	}

	private static String joinCoreLower(PunctWord[] tokens, int start, int end) {
		StringBuilder sb = new StringBuilder();
		for (int i = start; i < end; i++) {
			if (i > start) {
				sb.append(' ');
			}
			sb.append(tokens[i].coreLower());
		}
		return sb.toString();
	}

	private static boolean hasBreakingPunct(String[] words) {
		for (int i = 0; i < words.length - 1; i++) {
			String w = words[i];
			if (!w.isEmpty()) {
				char last = w.charAt(w.length() - 1);
				if (last == ',' || last == ':' || last == ';' || last == '.' || last == '!' || last == '?') {
					return true;
				}
			}
		}
		return false;
	}

	private static String[] stripMatchingOuterPunct(String en, String target) {
		PunctWord enPw = splitOuterPunct(en);
		PunctWord trPw = splitOuterPunct(target);
		String enOut = en;
		String trOut = target;
		if (!enPw.lead().isEmpty() && enPw.lead().equals(trPw.lead())) {
			enOut = enOut.substring(enPw.lead().length());
			trOut = trOut.substring(trPw.lead().length());
		}
		if (!enPw.trail().isEmpty() && enPw.trail().equals(trPw.trail())
				&& enOut.length() > enPw.trail().length()
				&& trOut.length() > trPw.trail().length()) {
			enOut = enOut.substring(0, enOut.length() - enPw.trail().length());
			trOut = trOut.substring(0, trOut.length() - trPw.trail().length());
		}
		return new String[]{enOut.trim(), trOut.trim()};
	}

	private static PunctWord splitOuterPunct(String token) {
		if (token == null || token.isEmpty()) {
			return new PunctWord("", "", "");
		}
		int len = token.length();
		int start = 0;
		while (start < len && isLeadingPunct(token.charAt(start))) {
			start++;
		}
		int end = len;
		while (end > start && isTrailingPunct(token.charAt(end - 1))) {
			end--;
		}
		if (start >= end) {
			return new PunctWord("", token, "");
		}
		return new PunctWord(token.substring(0, start), token.substring(start, end), token.substring(end));
	}

	private static boolean isLeadingPunct(char c) {
		return c == '(' || c == '[' || c == '{' || c == '"' || c == '\''
				|| c == '“' || c == '‘' || c == '«' || c == '¡' || c == '¿';
	}

	private static boolean isTrailingPunct(char c) {
		return c == ',' || c == ':' || c == ';' || c == '.' || c == '!' || c == '?'
				|| c == ')' || c == ']' || c == '}' || c == '"' || c == '\''
				|| c == '”' || c == '’' || c == '»' || c == '…';
	}

	private static String makeTemplateKey(String enPrefix, String enSuffix) {
		if (enPrefix.isEmpty()) {
			return "* " + enSuffix;
		}
		if (enSuffix.isEmpty()) {
			return enPrefix + " *";
		}
		return enPrefix + " * " + enSuffix;
	}

	private static String[] splitTemplateKey(String key) {
		if (key.startsWith("* ")) {
			return new String[]{"", key.substring(2)};
		}
		if (key.endsWith(" *")) {
			return new String[]{key.substring(0, key.length() - 2), ""};
		}
		int idx = key.indexOf(" * ");
		if (idx >= 0) {
			return new String[]{key.substring(0, idx), key.substring(idx + 3)};
		}
		return new String[]{"", ""};
	}

	private static String joinSlice(String[] arr, int start, int end) {
		if (start >= end) {
			return "";
		}
		StringBuilder sb = new StringBuilder();
		for (int i = start; i < end; i++) {
			if (i > start) {
				sb.append(' ');
			}
			sb.append(arr[i]);
		}
		return sb.toString();
	}

	private static int countWords(String text) {
		if (text == null || text.isBlank()) {
			return 0;
		}
		return splitWords(text).length;
	}

	private static int countNonStopWords(String text) {
		if (text == null || text.isBlank()) {
			return 0;
		}
		int count = 0;
		for (String w : splitWords(text)) {
			if (!STOP_WORDS.contains(w.toLowerCase(Locale.ROOT))) {
				count++;
			}
		}
		return count;
	}

	private static boolean isAcronym(String text) {
		return text.length() >= 2
				&& Character.isUpperCase(text.charAt(0))
				&& Character.isUpperCase(text.charAt(1));
	}

	private static String uppercaseFirst(String text) {
		if (text.isEmpty()) {
			return text;
		}
		return Character.toUpperCase(text.charAt(0)) + text.substring(1);
	}

	private static String lowercaseFirst(String text) {
		if (text.isEmpty()) {
			return text;
		}
		return Character.toLowerCase(text.charAt(0)) + text.substring(1);
	}

	private static void addVote(Map<String, Map<String, Integer>> map, String key, String value, int weight) {
		if (key.isEmpty() || value.isEmpty()) {
			return;
		}
		map.computeIfAbsent(key, ignored -> new HashMap<>())
				.merge(value, weight, Integer::sum);
	}

	private static Map<String, String> resolveWinners(Map<String, Map<String, Integer>> votes) {
		Map<String, String> out = new HashMap<>(votes.size());
		for (Map.Entry<String, Map<String, Integer>> entry : votes.entrySet()) {
			String bestVal = null;
			int bestScore = -1;
			for (Map.Entry<String, Integer> cand : entry.getValue().entrySet()) {
				int score = cand.getValue();
				if (score > bestScore
						|| (score == bestScore && bestVal != null && cand.getKey().compareTo(bestVal) < 0)) {
					bestScore = score;
					bestVal = cand.getKey();
				}
			}
			if (bestVal != null) {
				out.put(entry.getKey(), bestVal);
			}
		}
		return out;
	}

	private static String normalizeSpaces(String text) {
		return MULTI_SPACE.matcher(text.trim()).replaceAll(" ");
	}

	private static String[] splitWords(String text) {
		String trimmed = text.trim();
		if (trimmed.isEmpty()) {
			return new String[0];
		}
		return MULTI_SPACE.split(trimmed);
	}
}
