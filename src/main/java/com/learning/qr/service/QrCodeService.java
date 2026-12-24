package com.learning.qr.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeWriter;
import com.learning.qr.exception.QrDecodeException;
import com.learning.qr.exception.QrEncodeException;
import com.learning.qr.web.dto.QrDecodeResponse;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** Decodes and generates QR codes using ZXing. */
@Slf4j
@Service
public class QrCodeService {

  private static final String IMAGE_FORMAT = "PNG";
  private static final String IMAGE_MIME_TYPE = "image/png";

  /** 100 to 200 MB once decoded. The upload limit can't stop a 50 KB file that unpacks to gigabytes. */
  private static final long MAX_PIXELS = 25_000_000;

  /**
   * Java also reads TIFF and BMP, but those readers trust other numbers in the file, such as the size of a tile: a
   * TIFF of 1 KB can ask for gigabytes although its width and height are small.
   */
  private static final Set<String> ACCEPTED_FORMATS = Set.of("png", "jpeg");

  private static final Map<DecodeHintType, ?> DECODE_HINTS =
      Map.of(DecodeHintType.POSSIBLE_FORMATS, List.of(BarcodeFormat.QR_CODE));

  /** Without this ZXing encodes as ISO-8859-1 and silently turns every other character into '?'. */
  private static final Map<EncodeHintType, ?> ENCODE_HINTS =
      Map.of(EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name());

  /** Finds the QR code in an image and returns the text it holds. The caller closes the stream. */
  public QrDecodeResponse decode(InputStream imageStream) {
    BufferedImage image = readImage(imageStream);
    LuminanceSource source = new BufferedImageLuminanceSource(image);
    BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));

    try {
      Result result = new MultiFormatReader().decode(bitmap, DECODE_HINTS);
      log.info("QR_DECODE | decoded | format={}", result.getBarcodeFormat());
      return new QrDecodeResponse().text(result.getText()).format(result.getBarcodeFormat().name());
    } catch (NotFoundException e) {
      throw new QrDecodeException("No QR code could be found in the uploaded image");
    }
  }

  /**
   * Renders {@code text} as a PNG of {@code size} × {@code size} pixels, or larger when the text needs more
   * modules than that.
   */
  public QrCodeImage generate(String text, int size) {
    try {
      BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, ENCODE_HINTS);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      MatrixToImageWriter.writeToStream(matrix, IMAGE_FORMAT, out);
      log.info("QR_ENCODE | generated | size={}", size);
      return new QrCodeImage(out.toByteArray(), IMAGE_MIME_TYPE);
    } catch (WriterException | IOException e) {
      throw new QrEncodeException("Failed to generate the QR code: " + e.getMessage(), e);
    }
  }

  private BufferedImage readImage(InputStream imageStream) {
    try (ImageInputStream input = ImageIO.createImageInputStream(imageStream)) {
      Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
      if (!readers.hasNext()) {
        throw new QrDecodeException("Uploaded file is not a readable image");
      }
      ImageReader reader = readers.next();
      try {
        if (!ACCEPTED_FORMATS.contains(reader.getFormatName().toLowerCase(Locale.ROOT))) {
          throw new QrDecodeException("Only PNG and JPEG images are accepted");
        }
        reader.setInput(input, true, true);
        rejectOversized(reader);
        return reader.read(0);
      } finally {
        reader.dispose();
      }
    } catch (IOException | IllegalArgumentException | NegativeArraySizeException e) {
      // The last two come from readers that trust the numbers in a damaged header.
      throw new QrDecodeException("Failed to read the uploaded image: " + e.getMessage(), e);
    }
  }

  /** Reads only the image header, so an oversized image is refused before its pixels use any memory. */
  private static void rejectOversized(ImageReader reader) throws IOException {
    int width = reader.getWidth(0);
    int height = reader.getHeight(0);
    if ((long) width * height > MAX_PIXELS) {
      throw new QrDecodeException(
          "Image is too large: " + width + " x " + height + " pixels, the limit is " + MAX_PIXELS + " in total");
    }
  }
}
