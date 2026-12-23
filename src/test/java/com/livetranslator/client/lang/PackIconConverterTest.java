package com.livetranslator.client.lang;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;

import static org.junit.jupiter.api.Assertions.*;

class PackIconConverterTest {

	@Test
	void convertsLargeRectangularJpgToCenterCropped256SquarePng(@TempDir Path tempDir) throws Exception {
		Path srcJpg = tempDir.resolve("banner.jpg");
		BufferedImage wide = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = wide.createGraphics();
		g.setColor(Color.RED);
		g.fillRect(0, 0, 600, 400);
		// Paint center 400x400 square pure blue so center crop is verifiable
		g.setColor(Color.BLUE);
		g.fillRect(100, 0, 400, 400);
		g.dispose();
		assertTrue(ImageIO.write(wide, "jpg", srcJpg.toFile()));

		Path targetPng = tempDir.resolve("pack/pack.png");
		PackIconConverter.IconInfo info = PackIconConverter.convertToPackPng(srcJpg, targetPng);

		assertEquals(PackIconConverter.MAX_ICON_SIZE, info.width());
		assertEquals(PackIconConverter.MAX_ICON_SIZE, info.height());
		assertTrue(info.sizeBytes() > 0);
		assertTrue(Files.isRegularFile(targetPng));
		assertFalse(Files.exists(targetPng.resolveSibling("pack.png.tmp")));

		BufferedImage result = ImageIO.read(targetPng.toFile());
		assertNotNull(result);
		assertEquals(256, result.getWidth());
		assertEquals(256, result.getHeight());
		// Center pixel should be strongly blue (JPEG compression keeps B high and R low)
		Color center = new Color(result.getRGB(128, 128), true);
		assertTrue(center.getBlue() > 200 && center.getRed() < 50,
				"Expected blue center crop, got " + center);
	}

	@Test
	void preservesExactSizeAndTransparencyForSmallSquarePng(@TempDir Path tempDir) throws Exception {
		Path srcPng = tempDir.resolve("pixel_art.png");
		BufferedImage small = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		small.setRGB(0, 0, 0x00000000); // fully transparent corner
		small.setRGB(32, 32, 0xFF22CC88);
		assertTrue(ImageIO.write(small, "png", srcPng.toFile()));

		Path targetPng = tempDir.resolve("pack.png");
		PackIconConverter.IconInfo info = PackIconConverter.convertToPackPng(srcPng, targetPng);

		assertEquals(64, info.width());
		assertEquals(64, info.height());
		BufferedImage out = ImageIO.read(targetPng.toFile());
		assertEquals(64, out.getWidth());
		assertEquals(64, out.getHeight());
		assertEquals(0, (out.getRGB(0, 0) >>> 24) & 0xFF);
		assertEquals(0xFF22CC88, out.getRGB(32, 32));
	}

	@Test
	void centerCropsSmallRectangularImageWithoutUpscaling(@TempDir Path tempDir) throws Exception {
		Path srcBmp = tempDir.resolve("small_rect.bmp");
		BufferedImage rect = new BufferedImage(120, 80, BufferedImage.TYPE_INT_RGB);
		assertTrue(ImageIO.write(rect, "bmp", srcBmp.toFile()));

		Path targetPng = tempDir.resolve("pack.png");
		PackIconConverter.IconInfo info = PackIconConverter.convertToPackPng(srcBmp, targetPng);

		assertEquals(80, info.width());
		assertEquals(80, info.height());
	}

	@Test
	void rejectsInvalidNonImageFileCleanly(@TempDir Path tempDir) throws Exception {
		Path textFile = tempDir.resolve("not_an_image.txt");
		Files.writeString(textFile, "hello world", StandardCharsets.UTF_8);
		Path targetPng = tempDir.resolve("pack.png");

		assertThrows(IOException.class, () -> PackIconConverter.convertToPackPng(textFile, targetPng));
		assertFalse(Files.exists(targetPng));
		assertFalse(Files.exists(targetPng.resolveSibling("pack.png.tmp")));
	}

	@Test
	void cropsExactCustomSquareRegionWithoutStretching(@TempDir Path tempDir) throws Exception {
		BufferedImage quad = new BufferedImage(400, 200, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = quad.createGraphics();
		g.setColor(Color.RED);
		g.fillRect(0, 0, 200, 100);
		g.setColor(Color.GREEN);
		g.fillRect(200, 0, 200, 100);
		g.setColor(Color.BLUE);
		g.fillRect(0, 100, 200, 100);
		g.setColor(Color.YELLOW);
		g.fillRect(200, 100, 200, 100);
		g.dispose();

		Path targetPng = tempDir.resolve("pack.png");
		PackIconConverter.IconInfo info = PackIconConverter.convertToPackPng(quad, targetPng, 250, 100, 100);

		assertEquals(100, info.width());
		assertEquals(100, info.height());
		BufferedImage out = ImageIO.read(targetPng.toFile());
		assertEquals(100, out.getWidth());
		assertEquals(100, out.getHeight());
		assertEquals(Color.YELLOW.getRGB(), out.getRGB(50, 50));
		assertEquals(Color.YELLOW.getRGB(), out.getRGB(0, 0));
		assertEquals(Color.YELLOW.getRGB(), out.getRGB(99, 99));
	}

	@Test
	void stripsAllSourceMetadataChunksFromOutputPackPng(@TempDir Path tempDir) throws Exception {
		Path srcWithMeta = tempDir.resolve("with_metadata.png");
		BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setColor(new Color(0x33, 0xAA, 0x77));
		g.fillRect(0, 0, 64, 64);
		g.dispose();

		// Write PNG containing custom tEXt metadata chunks (Author + GPS comment)
		Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("png");
		assertTrue(writers.hasNext());
		ImageWriter writer = writers.next();
		try (ImageOutputStream ios = ImageIO.createImageOutputStream(srcWithMeta.toFile())) {
			writer.setOutput(ios);
			ImageWriteParam param = writer.getDefaultWriteParam();
			IIOMetadata metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(img), param);
			IIOMetadataNode root = new IIOMetadataNode("javax_imageio_png_1.0");
			IIOMetadataNode text = new IIOMetadataNode("tEXt");
			IIOMetadataNode authorEntry = new IIOMetadataNode("tEXtEntry");
			authorEntry.setAttribute("keyword", "Author");
			authorEntry.setAttribute("value", "SecretAuthorName");
			text.appendChild(authorEntry);
			IIOMetadataNode gpsEntry = new IIOMetadataNode("tEXtEntry");
			gpsEntry.setAttribute("keyword", "Comment");
			gpsEntry.setAttribute("value", "GPS:37.7749,-122.4194");
			text.appendChild(gpsEntry);
			root.appendChild(text);
			metadata.mergeTree("javax_imageio_png_1.0", root);
			writer.write(metadata, new IIOImage(img, null, metadata), param);
		} finally {
			writer.dispose();
		}

		// Confirm the source PNG actually contains the metadata strings
		String srcRaw = new String(Files.readAllBytes(srcWithMeta), StandardCharsets.ISO_8859_1);
		assertTrue(srcRaw.contains("SecretAuthorName"));
		assertTrue(srcRaw.contains("GPS:37.7749"));

		Path targetPng = tempDir.resolve("pack.png");
		PackIconConverter.convertToPackPng(srcWithMeta, targetPng, 0, 0, 64);

		String outRaw = new String(Files.readAllBytes(targetPng), StandardCharsets.ISO_8859_1);
		assertFalse(outRaw.contains("SecretAuthorName"), "Author metadata must be stripped");
		assertFalse(outRaw.contains("GPS:37.7749"), "GPS comment metadata must be stripped");
		assertFalse(outRaw.contains("tEXt"), "PNG tEXt chunks must not be copied");
		assertFalse(outRaw.contains("eXIf"), "PNG eXIf chunks must not be copied");
	}

	@Test
	void appliesExifOrientationAndProgressiveDownscaleCleanly(@TempDir Path tempDir) throws Exception {
		// Create 80x40 image with RED on left half, BLUE on right half
		BufferedImage raw = new BufferedImage(80, 40, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = raw.createGraphics();
		g.setColor(Color.RED);
		g.fillRect(0, 0, 40, 40);
		g.setColor(Color.BLUE);
		g.fillRect(40, 0, 40, 40);
		g.dispose();

		// Orientation 6 = rotate 90° CW -> becomes 40x80 with RED on top half, BLUE on bottom half
		BufferedImage rotated = PackIconConverter.applyExifOrientation(raw, 6);
		assertEquals(40, rotated.getWidth());
		assertEquals(80, rotated.getHeight());
		assertEquals(Color.RED.getRGB(), rotated.getRGB(20, 10));
		assertEquals(Color.BLUE.getRGB(), rotated.getRGB(20, 60));

		// Build a JPEG with an APP1 EXIF header setting Orientation = 6
		Path baseJpg = tempDir.resolve("base.jpg");
		assertTrue(ImageIO.write(raw, "jpg", baseJpg.toFile()));
		byte[] origBytes = Files.readAllBytes(baseJpg);
		// Minimal valid little-endian EXIF APP1 segment with Orientation = 6
		byte[] app1 = new byte[]{
				(byte) 0xFF, (byte) 0xE1, 0x00, 0x22, // APP1 marker + length 34 (2 + 32)
				'E', 'x', 'i', 'f', 0x00, 0x00,
				'I', 'I', 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00, // TIFF LE header, IFD0 at 8
				0x01, 0x00,                                   // 1 IFD entry
				0x12, 0x01, 0x03, 0x00, 0x01, 0x00, 0x00, 0x00, 0x06, 0x00, 0x00, 0x00, // Orientation = 6
				0x00, 0x00, 0x00, 0x00                        // next IFD = 0
		};
		byte[] exifJpg = new byte[origBytes.length + app1.length];
		System.arraycopy(origBytes, 0, exifJpg, 0, 2); // SOI FF D8
		System.arraycopy(app1, 0, exifJpg, 2, app1.length);
		System.arraycopy(origBytes, 2, exifJpg, 2 + app1.length, origBytes.length - 2);
		Path orientedJpg = tempDir.resolve("portrait_exif.jpg");
		Files.write(orientedJpg, exifJpg);

		assertEquals(6, PackIconConverter.readJpegExifOrientation(orientedJpg));
		BufferedImage loaded = PackIconConverter.loadSourceImage(orientedJpg);
		assertEquals(40, loaded.getWidth());
		assertEquals(80, loaded.getHeight());

		// Ensure an XMP APP1 segment before the EXIF APP1 segment does not hide Orientation = 6
		byte[] xmpPayload = "http://ns.adobe.com/xap/1.0/\0<x/>".getBytes(StandardCharsets.US_ASCII);
		int xmpSegLen = xmpPayload.length + 2;
		byte[] xmpApp1 = new byte[2 + xmpSegLen];
		xmpApp1[0] = (byte) 0xFF;
		xmpApp1[1] = (byte) 0xE1;
		xmpApp1[2] = (byte) ((xmpSegLen >>> 8) & 0xFF);
		xmpApp1[3] = (byte) (xmpSegLen & 0xFF);
		System.arraycopy(xmpPayload, 0, xmpApp1, 4, xmpPayload.length);
		byte[] xmpThenExif = new byte[origBytes.length + xmpApp1.length + app1.length];
		System.arraycopy(origBytes, 0, xmpThenExif, 0, 2);
		System.arraycopy(xmpApp1, 0, xmpThenExif, 2, xmpApp1.length);
		System.arraycopy(app1, 0, xmpThenExif, 2 + xmpApp1.length, app1.length);
		System.arraycopy(origBytes, 2, xmpThenExif, 2 + xmpApp1.length + app1.length, origBytes.length - 2);
		Path xmpThenExifJpg = tempDir.resolve("xmp_then_exif.jpg");
		Files.write(xmpThenExifJpg, xmpThenExif);
		assertEquals(6, PackIconConverter.readJpegExifOrientation(xmpThenExifJpg));

		// Verify progressive downscaling from >1024px to 256px
		BufferedImage large = new BufferedImage(1200, 1200, BufferedImage.TYPE_INT_ARGB);
		Graphics2D lg = large.createGraphics();
		lg.setColor(new Color(0x22, 0xAA, 0x55));
		lg.fillRect(0, 0, 1200, 1200);
		lg.dispose();
		Path outPng = tempDir.resolve("large_out.png");
		PackIconConverter.IconInfo info = PackIconConverter.convertToPackPng(large, outPng, 0, 0, 1200);
		assertEquals(256, info.width());
		assertEquals(256, info.height());
	}
}
