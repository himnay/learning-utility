package com.learning.qr.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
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
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class QrCodeServiceTest {

  private final QrCodeService service = new QrCodeService();

  @Test
  @DisplayName("decode() reads back the exact text encoded into a generated QR image")
  void decodeReadsBackEncodedText() throws WriterException, IOException {
    InputStream qrImage = generateQrImage("https://example.com/learning-utility");

    QrDecodeResponse response = service.decode(qrImage);

    assertThat(response.getText()).isEqualTo("https://example.com/learning-utility");
    assertThat(response.getFormat()).isEqualTo("QR_CODE");
  }

  @Test
  @DisplayName("generate() produces a PNG that decodes back to the original text")
  void generateProducesDecodableImage() throws Exception {
    QrCodeImage image = service.generate("https://example.com/learning-utility", 250);

    assertThat(image.mimeType()).isEqualTo("image/png");
    assertThat(decodeBytes(image.bytes())).isEqualTo("https://example.com/learning-utility");
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"café", "€5", "日本語", "🎉 done"})
  @DisplayName("generate() keeps every character instead of turning the non-Latin ones into '?'")
  void generateKeepsNonLatinText(String text) throws Exception {
    assertThat(decodeBytes(service.generate(text, 250).bytes())).isEqualTo(text);
  }

  @Test
  @DisplayName("generate() throws QrEncodeException when the text is longer than any QR code can hold")
  void generateThrowsWhenTextTooLong() {
    String tooLong = "x".repeat(5000);

    assertThatThrownBy(() -> service.generate(tooLong, 100)).isInstanceOf(QrEncodeException.class);
  }

  @Test
  @DisplayName("decode() throws QrDecodeException when the image contains no QR code")
  void decodeThrowsWhenNoQrCodeFound() throws IOException {
    InputStream blankImage = generateBlankImage();

    assertThatThrownBy(() -> service.decode(blankImage))
        .isInstanceOf(QrDecodeException.class)
        .hasMessageContaining("No QR code");
  }

  @Test
  @DisplayName("decode() throws QrDecodeException when the input isn't a readable image at all")
  void decodeThrowsWhenNotAnImage() {
    InputStream garbage = new ByteArrayInputStream("not an image".getBytes());

    assertThatThrownBy(() -> service.decode(garbage)).isInstanceOf(QrDecodeException.class);
  }

  @Test
  @DisplayName("decode() refuses a small file that would unpack to a huge image")
  void decodeRefusesADecompressionBomb() throws IOException {
    ByteArrayOutputStream bomb = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(6000, 6000, BufferedImage.TYPE_BYTE_BINARY), "PNG", bomb);
    assertThat(bomb.size()).isLessThan(10_000);

    assertThatThrownBy(() -> service.decode(new ByteArrayInputStream(bomb.toByteArray())))
        .isInstanceOf(QrDecodeException.class)
        .hasMessageContaining("too large: 6000 x 6000");
  }

  @Test
  @DisplayName("decode() throws QrDecodeException when the image header is damaged")
  void decodeThrowsWhenTheHeaderIsDamaged() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB), "PNG", out);
    byte[] png = out.toByteArray();
    png[16] = (byte) 0xFF; // highest byte of the width, which makes it negative

    assertThatThrownBy(() -> service.decode(new ByteArrayInputStream(png))).isInstanceOf(QrDecodeException.class);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"TIFF", "BMP", "GIF"})
  @DisplayName("decode() accepts only PNG and JPEG")
  void decodeRefusesOtherFormats(String format) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB), format, out);

    assertThatThrownBy(() -> service.decode(new ByteArrayInputStream(out.toByteArray())))
        .isInstanceOf(QrDecodeException.class)
        .hasMessageContaining("Only PNG and JPEG");
  }

  @Test
  @DisplayName("decode() reads a JPEG")
  void decodeReadsAJpeg() throws Exception {
    BufferedImage image = ImageIO.read(generateQrImage("from a photo"));
    BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
    rgb.getGraphics().drawImage(image, 0, 0, null);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(rgb, "JPEG", out);

    assertThat(service.decode(new ByteArrayInputStream(out.toByteArray())).getText()).isEqualTo("from a photo");
  }

  private static InputStream generateQrImage(String text) throws WriterException, IOException {
    BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 250, 250);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    MatrixToImageWriter.writeToStream(matrix, "PNG", out);
    return new ByteArrayInputStream(out.toByteArray());
  }

  private static InputStream generateBlankImage() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB), "PNG", out);
    return new ByteArrayInputStream(out.toByteArray());
  }

  private static String decodeBytes(byte[] pngBytes) throws Exception {
    BufferedImage bufferedImage = ImageIO.read(new ByteArrayInputStream(pngBytes));
    BinaryBitmap bitmap =
        new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(bufferedImage)));
    Result result = new MultiFormatReader().decode(bitmap);
    return result.getText();
  }
}
