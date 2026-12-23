package com.livetranslator.client.lang;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Loads user-supplied images (PNG, JPG, BMP, GIF), supports interactive square cropping,
 * and writes a clean, metadata-free RGBA {@code pack.png} atomically.
 *
 * <p>Because only decoded pixels are painted onto a fresh {@link BufferedImage} and re-encoded
 * as a clean PNG, all source metadata (EXIF, GPS, timestamps, camera info, XMP/IPTC, PNG text
 * chunks, ICC profiles) is completely stripped from the output {@code pack.png}.
 */
public final class PackIconConverter {
	public static final int MAX_ICON_SIZE = 256;

	public record IconInfo(Path iconPath, int width, int height, long sizeBytes) {
	}

	public record PreviewData(byte[] pngBytes, int width, int height) {
	}

	private PackIconConverter() {
	}

	/**
	 * Decodes {@code sourceImage} into a {@link BufferedImage}, throwing a clear {@link IOException}
	 * if missing or unsupported.
	 */
	public static BufferedImage loadSourceImage(Path sourceImage) throws IOException {
		if (sourceImage == null || !Files.isRegularFile(sourceImage)) {
			throw new IOException("Selected image file does not exist");
		}
		BufferedImage src = ImageIO.read(sourceImage.toFile());
		if (src == null) {
			throw new IOException("Unsupported or unreadable image format (use PNG, JPG, BMP, or GIF)");
		}
		if (src.getWidth() <= 0 || src.getHeight() <= 0) {
			throw new IOException("Image has invalid dimensions");
		}
		int orientation = readJpegExifOrientation(sourceImage);
		if (orientation > 1 && orientation <= 8) {
			return applyExifOrientation(src, orientation);
		}
		return src;
	}

	/**
	 * Encodes a display-sized PNG copy of {@code src} (at most {@code maxDim} on its longest edge)
	 * so any format (JPG/BMP/GIF/PNG) can be uploaded directly to Minecraft's {@code NativeImage}.
	 */
	public static PreviewData encodePreviewPng(BufferedImage src, int maxDim) throws IOException {
		int srcW = src.getWidth();
		int srcH = src.getHeight();
		int longest = Math.max(srcW, srcH);
		int outW = srcW;
		int outH = srcH;
		if (maxDim > 0 && longest > maxDim) {
			double ratio = maxDim / (double) longest;
			outW = Math.max(1, (int) Math.round(srcW * ratio));
			outH = Math.max(1, (int) Math.round(srcH * ratio));
		}

		BufferedImage preview = progressiveScale(src, 0, 0, srcW, srcH, outW, outH);

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		if (!ImageIO.write(preview, "png", baos)) {
			throw new IOException("PNG encoder unavailable");
		}
		return new PreviewData(baos.toByteArray(), outW, outH);
	}

	/**
	 * Center-crops {@code sourceImage} to a square, downscales to at most {@value #MAX_ICON_SIZE}x{@value #MAX_ICON_SIZE},
	 * and writes it atomically as a clean, metadata-free RGBA PNG to {@code targetPackPng}.
	 */
	public static IconInfo convertToPackPng(Path sourceImage, Path targetPackPng) throws IOException {
		BufferedImage src = loadSourceImage(sourceImage);
		int side = Math.min(src.getWidth(), src.getHeight());
		int cropX = (src.getWidth() - side) / 2;
		int cropY = (src.getHeight() - side) / 2;
		return convertToPackPng(src, targetPackPng, cropX, cropY, side);
	}

	/**
	 * Crops the specified square region from {@code sourceImage} and saves a clean, metadata-free {@code pack.png}.
	 */
	public static IconInfo convertToPackPng(Path sourceImage, Path targetPackPng,
											int cropX, int cropY, int cropSide) throws IOException {
		BufferedImage src = loadSourceImage(sourceImage);
		return convertToPackPng(src, targetPackPng, cropX, cropY, cropSide);
	}

	/**
	 * Crops the specified square region from {@code src} (clamped cleanly to source bounds),
	 * downscales to at most {@value #MAX_ICON_SIZE}x{@value #MAX_ICON_SIZE} (preserving exact pixel
	 * dimensions for smaller squares), and writes a clean, metadata-free RGBA PNG atomically.
	 */
	public static IconInfo convertToPackPng(BufferedImage src, Path targetPackPng,
											int cropX, int cropY, int cropSide) throws IOException {
		if (src == null) {
			throw new IOException("Source image must not be null");
		}
		if (targetPackPng == null) {
			throw new IOException("Target pack.png path must not be null");
		}

		int srcW = src.getWidth();
		int srcH = src.getHeight();
		if (srcW <= 0 || srcH <= 0) {
			throw new IOException("Image has invalid dimensions");
		}

		int maxSide = Math.min(srcW, srcH);
		int safeSide = Math.max(1, Math.min(cropSide, maxSide));
		int safeX = Math.max(0, Math.min(cropX, srcW - safeSide));
		int safeY = Math.max(0, Math.min(cropY, srcH - safeSide));
		int targetSide = Math.min(safeSide, MAX_ICON_SIZE);

		// Painting into a fresh BufferedImage discards all EXIF/GPS/XMP/IPTC/tEXt metadata completely;
		// progressive multi-step halving avoids aliasing when downscaling large photos by >2x.
		BufferedImage out = progressiveScale(src, safeX, safeY, safeSide, safeSide, targetSide, targetSide);

		Path normalizedTarget = targetPackPng.toAbsolutePath().normalize();
		Path parent = normalizedTarget.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path tmp = normalizedTarget.resolveSibling(normalizedTarget.getFileName().toString() + ".tmp");
		try {
			boolean written = ImageIO.write(out, "png", tmp.toFile());
			if (!written) {
				throw new IOException("PNG encoder unavailable");
			}
			try {
				Files.move(tmp, normalizedTarget, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, normalizedTarget, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException | RuntimeException e) {
			try {
				Files.deleteIfExists(tmp);
			} catch (IOException ignored) {
			}
			throw e;
		}

		return new IconInfo(normalizedTarget, targetSide, targetSide, Files.size(normalizedTarget));
	}

	/**
	 * Inspects an existing {@code pack.png} on disk and returns its dimensions & size, or null if absent/invalid.
	 */
	public static IconInfo readIconInfo(Path packPng) {
		if (packPng == null || !Files.isRegularFile(packPng)) {
			return null;
		}
		try {
			BufferedImage img = ImageIO.read(packPng.toFile());
			if (img == null) {
				return null;
			}
			return new IconInfo(packPng.toAbsolutePath().normalize(), img.getWidth(), img.getHeight(), Files.size(packPng));
		} catch (Exception ignored) {
			return null;
		}
	}

	/**
	 * Scales the specified source rectangle to {@code targetW} x {@code targetH} using progressive
	 * 50% halving passes whenever downscaling by more than 2x, eliminating single-pass aliasing.
	 */
	private static BufferedImage progressiveScale(BufferedImage src, int sx, int sy, int sw, int sh,
												  int targetW, int targetH) {
		BufferedImage current = src;
		int curX = sx;
		int curY = sy;
		int curW = sw;
		int curH = sh;

		while (curW > targetW * 2 || curH > targetH * 2) {
			int nextW = Math.max(targetW, curW / 2);
			int nextH = Math.max(targetH, curH / 2);
			BufferedImage step = new BufferedImage(nextW, nextH, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = step.createGraphics();
			try {
				g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
				g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
				g.drawImage(current, 0, 0, nextW, nextH, curX, curY, curX + curW, curY + curH, null);
			} finally {
				g.dispose();
			}
			current = step;
			curX = 0;
			curY = 0;
			curW = nextW;
			curH = nextH;
		}

		BufferedImage out = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		try {
			if (targetW != curW || targetH != curH) {
				g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
				g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			}
			g.drawImage(current, 0, 0, targetW, targetH, curX, curY, curX + curW, curY + curH, null);
		} finally {
			g.dispose();
		}
		return out;
	}

	/**
	 * Reads the EXIF Orientation tag (1..8) from a JPEG file header, returning 1 for non-JPEG
	 * files or when no valid EXIF orientation tag is present.
	 */
	static int readJpegExifOrientation(Path file) {
		try (InputStream in = Files.newInputStream(file)) {
			int b0 = in.read();
			int b1 = in.read();
			if (b0 != 0xFF || b1 != 0xD8) {
				return 1; // Not JPEG
			}
			while (true) {
				int markerPrefix = in.read();
				if (markerPrefix == -1) {
					return 1;
				}
				if (markerPrefix != 0xFF) {
					continue;
				}
				int marker;
				do {
					marker = in.read();
					if (marker == -1) {
						return 1;
					}
				} while (marker == 0xFF);

				// Start of Scan / End of Image
				if (marker == 0xDA || marker == 0xD9) {
					return 1;
				}
				// Standalone markers without length
				if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
					continue;
				}
				int lenHi = in.read();
				int lenLo = in.read();
				if (lenHi == -1 || lenLo == -1) {
					return 1;
				}
				int segLen = ((lenHi << 8) | lenLo) - 2;
				if (segLen < 0) {
					return 1;
				}
				if (marker == 0xE1 && segLen >= 14) {
					byte[] data = in.readNBytes(segLen);
					if (data.length < segLen) {
						return 1;
					}
					int orient = parseExifOrientation(data);
					if (orient >= 1 && orient <= 8) {
						return orient;
					}
				} else {
					long remaining = segLen;
					while (remaining > 0) {
						long skipped = in.skip(remaining);
						if (skipped <= 0) {
							if (in.read() == -1) {
								return 1;
							}
							remaining--;
						} else {
							remaining -= skipped;
						}
					}
				}
			}
		} catch (Exception ignored) {
			return 1;
		}
	}

	private static int parseExifOrientation(byte[] data) {
		if (data.length < 14
				|| data[0] != 'E' || data[1] != 'x' || data[2] != 'i' || data[3] != 'f'
				|| data[4] != 0 || data[5] != 0) {
			return 0;
		}
		int tiff = 6;
		boolean littleEndian;
		if (data[tiff] == 'I' && data[tiff + 1] == 'I') {
			littleEndian = true;
		} else if (data[tiff] == 'M' && data[tiff + 1] == 'M') {
			littleEndian = false;
		} else {
			return 0;
		}
		if (readU16(data, tiff + 2, littleEndian) != 42) {
			return 0;
		}
		long ifdOffset = readU32(data, tiff + 4, littleEndian);
		if (ifdOffset < 8 || tiff + ifdOffset + 2 > data.length) {
			return 0;
		}
		int ifd = (int) (tiff + ifdOffset);
		int count = readU16(data, ifd, littleEndian);
		for (int i = 0; i < count; i++) {
			int entry = ifd + 2 + i * 12;
			if (entry + 12 > data.length) {
				break;
			}
			int tag = readU16(data, entry, littleEndian);
			if (tag == 0x0112) {
				int val = readU16(data, entry + 8, littleEndian);
				return (val >= 1 && val <= 8) ? val : 0;
			}
		}
		return 0;
	}

	private static int readU16(byte[] data, int off, boolean le) {
		int a = data[off] & 0xFF;
		int b = data[off + 1] & 0xFF;
		return le ? (a | (b << 8)) : ((a << 8) | b);
	}

	private static long readU32(byte[] data, int off, boolean le) {
		long b0 = data[off] & 0xFFL;
		long b1 = data[off + 1] & 0xFFL;
		long b2 = data[off + 2] & 0xFFL;
		long b3 = data[off + 3] & 0xFFL;
		return le ? (b0 | (b1 << 8) | (b2 << 16) | (b3 << 24))
				: ((b0 << 24) | (b1 << 16) | (b2 << 8) | b3);
	}

	static BufferedImage applyExifOrientation(BufferedImage src, int orientation) {
		int w = src.getWidth();
		int h = src.getHeight();
		boolean swapDims = (orientation >= 5 && orientation <= 8);
		int outW = swapDims ? h : w;
		int outH = swapDims ? w : h;

		AffineTransform tx = new AffineTransform();
		switch (orientation) {
			case 2 -> { // Flip horizontal
				tx.translate(w, 0);
				tx.scale(-1, 1);
			}
			case 3 -> { // Rotate 180
				tx.translate(w, h);
				tx.rotate(Math.PI);
			}
			case 4 -> { // Flip vertical
				tx.translate(0, h);
				tx.scale(1, -1);
			}
			case 5 -> { // Transpose
				tx.rotate(Math.PI / 2);
				tx.scale(1, -1);
			}
			case 6 -> { // Rotate 90 CW
				tx.translate(h, 0);
				tx.rotate(Math.PI / 2);
			}
			case 7 -> { // Transverse
				tx.translate(h, w);
				tx.rotate(-Math.PI / 2);
				tx.scale(1, -1);
			}
			case 8 -> { // Rotate 270 CW (90 CCW)
				tx.translate(0, w);
				tx.rotate(-Math.PI / 2);
			}
			default -> {
				return src;
			}
		}

		BufferedImage rotated = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = rotated.createGraphics();
		try {
			g.drawImage(src, tx, null);
		} finally {
			g.dispose();
		}
		return rotated;
	}
}
