package com.learning.qr.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learning.common.web.GlobalExceptionHandler;
import com.learning.qr.exception.QrDecodeException;
import com.learning.qr.service.QrCodeImage;
import com.learning.qr.service.QrCodeService;
import com.learning.qr.web.dto.QrDecodeResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {QrCodeController.class, GlobalExceptionHandler.class})
class QrCodeControllerTest {

  @Autowired private MockMvc mockMvc;
  @MockitoBean private QrCodeService qrCodeService;

  @Test
  @DisplayName("GET /qr/generate returns 200 with a PNG image")
  void generateReturnsPngImage() throws Exception {
    byte[] pngBytes = "fake-png-bytes".getBytes();
    when(qrCodeService.generate(eq("hello"), anyInt())).thenReturn(new QrCodeImage(pngBytes, "image/png"));

    mockMvc
        .perform(get("/qr/generate").param("text", "hello"))
        .andExpect(status().isOk())
        .andExpect(content().contentType(MediaType.IMAGE_PNG))
        .andExpect(content().bytes(pngBytes));
  }

  @Test
  @DisplayName("GET /qr/generate with an empty text returns 400 without calling the service")
  void generateWithEmptyTextReturns400() throws Exception {
    mockMvc.perform(get("/qr/generate").param("text", "")).andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("GET /qr/generate with an out-of-range size returns 400 without calling the service")
  void generateWithInvalidSizeReturns400() throws Exception {
    mockMvc
        .perform(get("/qr/generate").param("text", "hello").param("size", "50"))
        .andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("POST /qr/scan returns 200 with the decoded text and format")
  void scanReturnsDecodedResult() throws Exception {
    when(qrCodeService.decode(any())).thenReturn(new QrDecodeResponse().text("hello").format("QR_CODE"));

    MockMultipartFile file = new MockMultipartFile("file", "qr.png", "image/png", "fake-bytes".getBytes());

    mockMvc
        .perform(multipart("/qr/scan").file(file))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.text").value("hello"))
        .andExpect(jsonPath("$.format").value("QR_CODE"));
  }

  @Test
  @DisplayName("POST /qr/scan with an empty file returns 400 without calling the service")
  void scanWithEmptyFileReturns400() throws Exception {
    MockMultipartFile emptyFile = new MockMultipartFile("file", "qr.png", "image/png", new byte[0]);

    mockMvc.perform(multipart("/qr/scan").file(emptyFile)).andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("A QrDecodeException from the service surfaces as 400")
  void scanServiceExceptionReturns400() throws Exception {
    when(qrCodeService.decode(any())).thenThrow(new QrDecodeException("No QR code could be found"));

    MockMultipartFile file = new MockMultipartFile("file", "qr.png", "image/png", "fake-bytes".getBytes());

    mockMvc
        .perform(multipart("/qr/scan").file(file))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("No QR code could be found"));
  }

  @Test
  @DisplayName("POST /qr/scan closes the uploaded file")
  void scanClosesTheUpload() throws Exception {
    AtomicBoolean closed = new AtomicBoolean();
    MockMultipartFile file =
        new MockMultipartFile("file", "qr.png", "image/png", "fake-bytes".getBytes()) {
          @Override
          public InputStream getInputStream() throws IOException {
            return new ByteArrayInputStream(getBytes()) {
              @Override
              public void close() {
                closed.set(true);
              }
            };
          }
        };
    when(qrCodeService.decode(any())).thenReturn(new QrDecodeResponse().text("hello").format("QR_CODE"));

    mockMvc.perform(multipart("/qr/scan").file(file)).andExpect(status().isOk());

    assertThat(closed).isTrue();
  }

  @Test
  @DisplayName("An unexpected exception returns 500 without its internal message")
  void unexpectedErrorHidesInternals() throws Exception {
    when(qrCodeService.generate(any(), anyInt())).thenThrow(new IllegalStateException("password=secret"));

    mockMvc
        .perform(get("/qr/generate").param("text", "hello"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.message").value("Unexpected error, see the server log"));
  }

  @Test
  @DisplayName("An error is JSON even for a client that accepts only image/png, as Swagger UI does")
  void errorsAreJsonForImageClients() throws Exception {
    mockMvc
        .perform(get("/qr/generate").param("text", "hello").param("size", "5").accept(MediaType.IMAGE_PNG))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("size must be between 100 and 1000"));
    mockMvc
        .perform(get("/qr/generate").accept(MediaType.IMAGE_PNG))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400));
  }

  @Test
  @DisplayName("GET /qr/generate without the text parameter returns 400, not 500")
  void generateWithoutTextReturns400() throws Exception {
    mockMvc
        .perform(get("/qr/generate"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400));
  }

  @Test
  @DisplayName("GET /qr/generate with a non-numeric size returns 400, not 500")
  void generateWithNonNumericSizeReturns400() throws Exception {
    mockMvc.perform(get("/qr/generate").param("text", "hello").param("size", "big")).andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("POST /qr/scan without a file part returns 400, not 500")
  void scanWithoutFilePartReturns400() throws Exception {
    mockMvc.perform(multipart("/qr/scan")).andExpect(status().isBadRequest());
  }
}
