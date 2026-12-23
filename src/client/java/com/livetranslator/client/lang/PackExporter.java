package com.livetranslator.client.lang;

import com.livetranslator.client.config.TranslatorConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Packages a translation resource pack into a clean, publish-ready {@code .zip} archive.
 * Bundles only release files ({@code pack.mcmeta}, optional {@code pack.png}, and {@code assets/**})
 * while automatically excluding working/dev files ({@code flags.json}, {@code glossary.json},
 * {@code ref_*.json}, {@code *.tmp}, OS metadata, and previous exports).
 */
public final class PackExporter {
	public static final String EXPORTS_DIR_NAME = "exports";

	private static final Set<String> EXCLUDED_EXACT_NAMES = Set.of(
			"flags.json",
			"glossary.json",
			"qa_ignores.json",
			".ds_store",
			"thumbs.db",
			"desktop.ini"
	);

	public record ExportResult(
			Path zipPath,
			int fileCount,
			int namespaceCount,
			long sizeBytes,
			boolean includedPackIcon
	) {
	}

	private PackExporter() {
	}

	/**
	 * Computes the default export archive base name (without {@code .zip}), avoiding a duplicated language suffix.
	 */
	public static String defaultZipBaseName(String packFolder, String languageCode) {
		String safeFolder = TranslatorConfig.sanitizeFolderName(packFolder);
		String safeLang = TranslatorConfig.sanitizeLangCode(languageCode);
		String lowerFolder = safeFolder.toLowerCase(Locale.ROOT);
		String lowerLang = safeLang.toLowerCase(Locale.ROOT);
		return (lowerFolder.endsWith("-" + lowerLang) || lowerFolder.endsWith("_" + lowerLang))
				? safeFolder
				: (safeFolder + "-" + safeLang);
	}

	/**
	 * Sanitizes a user-chosen resource pack export name into a safe archive base name (without {@code .zip}).
	 */
	public static String sanitizeExportName(String rawName, String fallbackBaseName) {
		String trimmed = rawName == null ? "" : rawName.trim();
		if (trimmed.toLowerCase(Locale.ROOT).endsWith(".zip")) {
			trimmed = trimmed.substring(0, trimmed.length() - 4).trim();
		}
		String fallback = TranslatorConfig.sanitizeFolderName(fallbackBaseName);
		if (trimmed.isEmpty()) {
			return fallback;
		}
		return TranslatorConfig.sanitizeSafeFileName(trimmed, fallback);
	}

	/**
	 * Computes the export archive path inside {@code <packRoot>/exports/<packName>.zip}.
	 */
	public static Path exportPathForName(Path packRoot, String packName, String fallbackFolder, String languageCode) {
		String fallbackBase = defaultZipBaseName(fallbackFolder, languageCode);
		String safeBase = sanitizeExportName(packName, fallbackBase);
		return packRoot.resolve(EXPORTS_DIR_NAME).resolve(safeBase + ".zip");
	}

	/**
	 * Computes the default export archive path inside {@code <packRoot>/exports/<Pack-Folder>-<langCode>.zip}.
	 */
	public static Path defaultExportPath(Path packRoot, String packFolder, String languageCode) {
		return packRoot.resolve(EXPORTS_DIR_NAME).resolve(defaultZipBaseName(packFolder, languageCode) + ".zip");
	}

	/**
	 * Returns true if the given relative path (inside {@code assets/}) should be excluded from release exports.
	 */
	public static boolean isExcludedAssetFile(Path relativePath) {
		if (relativePath == null) {
			return true;
		}
		for (Path segment : relativePath) {
			String name = segment.toString();
			if (name.isEmpty()) {
				return true;
			}
			String lower = name.toLowerCase(Locale.ROOT);
			if (EXCLUDED_EXACT_NAMES.contains(lower)) {
				return true;
			}
			if (lower.endsWith(".tmp")) {
				return true;
			}
		}
		Path fileNamePath = relativePath.getFileName();
		if (fileNamePath == null) {
			return true;
		}
		String fileLower = fileNamePath.toString().toLowerCase(Locale.ROOT);
		return fileLower.startsWith("ref_") && fileLower.endsWith(".json");
	}

	/**
	 * Packages {@code packRoot} into {@code outputZip} atomically.
	 * Only {@code pack.mcmeta}, optional {@code pack.png}, and clean files under {@code assets/} are included.
	 */
	public static ExportResult exportPack(Path packRoot, Path outputZip) throws IOException {
		if (packRoot == null || !Files.isDirectory(packRoot)) {
			throw new IOException("Pack directory does not exist: " + packRoot);
		}
		if (outputZip == null) {
			throw new IOException("Output ZIP path must not be null");
		}

		Path normalizedRoot = packRoot.toAbsolutePath().normalize();
		Path mcmeta = normalizedRoot.resolve("pack.mcmeta");
		if (!Files.isRegularFile(mcmeta)) {
			throw new IOException("pack.mcmeta is missing in " + normalizedRoot);
		}

		record FileEntry(String zipEntryName, Path sourceFile) {
		}

		List<FileEntry> entries = new ArrayList<>();
		entries.add(new FileEntry("pack.mcmeta", mcmeta));

		boolean includedIcon = false;
		Path packIcon = normalizedRoot.resolve("pack.png");
		if (Files.isRegularFile(packIcon)) {
			entries.add(new FileEntry("pack.png", packIcon));
			includedIcon = true;
		}

		Set<String> namespaces = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		Path assetsDir = normalizedRoot.resolve("assets");
		if (Files.isDirectory(assetsDir)) {
			List<FileEntry> assetEntries = new ArrayList<>();
			try (Stream<Path> walk = Files.walk(assetsDir)) {
				List<Path> files = walk.filter(Files::isRegularFile).toList();
				for (Path file : files) {
					Path normalizedFile = file.toAbsolutePath().normalize();
					if (!normalizedFile.startsWith(normalizedRoot)) {
						continue;
					}
					Path relUnderAssets = assetsDir.relativize(normalizedFile);
					if (isExcludedAssetFile(relUnderAssets)) {
						continue;
					}
					if (relUnderAssets.getNameCount() >= 2) {
						namespaces.add(relUnderAssets.getName(0).toString());
					}
					Path relFromRoot = normalizedRoot.relativize(normalizedFile);
					String entryName = toZipEntryName(relFromRoot);
					assetEntries.add(new FileEntry(entryName, normalizedFile));
				}
			}
			assetEntries.sort(Comparator.comparing(FileEntry::zipEntryName));
			entries.addAll(assetEntries);
		}

		Path normalizedOut = outputZip.toAbsolutePath().normalize();
		Path outParent = normalizedOut.getParent();
		if (outParent != null) {
			Files.createDirectories(outParent);
		}

		Path tmpZip = normalizedOut.resolveSibling(normalizedOut.getFileName().toString() + ".tmp");
		try {
			try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tmpZip), StandardCharsets.UTF_8)) {
				for (FileEntry fe : entries) {
					ZipEntry zipEntry = new ZipEntry(fe.zipEntryName());
					zipEntry.setTime(Files.getLastModifiedTime(fe.sourceFile()).toMillis());
					zos.putNextEntry(zipEntry);
					Files.copy(fe.sourceFile(), zos);
					zos.closeEntry();
				}
			}
			try {
				Files.move(tmpZip, normalizedOut, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmpZip, normalizedOut, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException | RuntimeException e) {
			try {
				Files.deleteIfExists(tmpZip);
			} catch (IOException ignored) {
			}
			throw e;
		}

		long sizeBytes = Files.size(normalizedOut);
		return new ExportResult(normalizedOut, entries.size(), namespaces.size(), sizeBytes, includedIcon);
	}

	private static String toZipEntryName(Path relativePath) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < relativePath.getNameCount(); i++) {
			if (i > 0) {
				sb.append('/');
			}
			sb.append(relativePath.getName(i).toString());
		}
		return sb.toString();
	}
}
