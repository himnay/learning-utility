package com.learning.qr.exception;

/** Thrown when text can't be rendered as a QR code (e.g. longer than the largest QR code can hold). */
public class QrEncodeException extends RuntimeException {

  public QrEncodeException(String message) {
    super(message);
  }

  public QrEncodeException(String message, Throwable cause) {
    super(message, cause);
  }
}
