package com.learning.totp.service;

import com.learning.totp.domain.TotpSeed;
import com.learning.totp.exception.CodeGenerationFailedException;
import com.learning.totp.exception.TotpAccountNotFoundException;
import com.learning.totp.exception.TotpQrGenerationException;
import com.learning.totp.repository.TotpSeedRepository;
import com.learning.totp.web.dto.TotpGenerateResponse;
import com.learning.totp.web.dto.TotpVerifyResponse;
import dev.samstevens.totp.code.CodeGenerator;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import dev.samstevens.totp.code.HashingAlgorithm;
import dev.samstevens.totp.exceptions.CodeGenerationException;
import dev.samstevens.totp.exceptions.QrGenerationException;
import dev.samstevens.totp.qr.QrData;
import dev.samstevens.totp.qr.QrGenerator;
import dev.samstevens.totp.qr.ZxingPngQrGenerator;
import dev.samstevens.totp.secret.DefaultSecretGenerator;
import dev.samstevens.totp.secret.SecretGenerator;
import dev.samstevens.totp.time.SystemTimeProvider;
import dev.samstevens.totp.time.TimeProvider;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.OptionalLong;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Generates and verifies time-based one-time codes (RFC 6238) using dev.samstevens.totp. Seeds
 * are persisted in Postgres ({@link TotpSeedRepository}) keyed by account name.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TotpService {

  private static final String ISSUER = "learning-utility";
  private static final int DIGITS = 6;
  private static final int PERIOD_SECONDS = 30;

  /** Also accept the code of the step before and after, for clock drift and slow typing. */
  private static final int ALLOWED_DRIFT_STEPS = 1;

  private final TotpSeedRepository seedRepository;
  private final TotpVerifyRateLimiter rateLimiter;
  private final SecretGenerator secretGenerator = new DefaultSecretGenerator();
  private final TimeProvider timeProvider = new SystemTimeProvider();
  private final CodeGenerator codeGenerator = new DefaultCodeGenerator(HashingAlgorithm.SHA1, DIGITS);
  private final QrGenerator qrGenerator = new ZxingPngQrGenerator();

  /** Creates a new secret for the account and saves it. An existing secret is replaced and stops working. */
  public TotpGenerateResponse generate(String accountName) {
    String secret = secretGenerator.generate();
    seedRepository.upsert(accountName, secret);
    log.info("TOTP | seed generated and saved | accountName={}", accountName);

    String currentCode = codeAt(secret, currentTimeStep());
    QrData qrData = buildQrData(accountName, secret);

    return new TotpGenerateResponse()
        .accountName(accountName)
        .secret(secret)
        .currentCode(currentCode)
        .otpAuthUri(qrData.getUri());
  }

  /**
   * Checks a code. Each code works once (RFC 6238 §5.2): its time step must be newer than the last accepted one,
   * otherwise an intercepted code could be replayed while it is still in the window.
   */
  public TotpVerifyResponse verify(String accountName, String code) {
    TotpSeed seed = findSeedOrThrow(accountName);
    rateLimiter.recordAttempt(accountName);

    OptionalLong matchingStep = findMatchingTimeStep(seed.secret(), code);
    boolean valid = matchingStep.isPresent() && seedRepository.markStepUsed(accountName, matchingStep.getAsLong());
    log.info("TOTP | verify | accountName={} | valid={}", accountName, valid);
    if (valid) {
      rateLimiter.reset(accountName);
    }
    return new TotpVerifyResponse().valid(valid);
  }

  /** Renders the saved seed's enrollment URI as a scannable QR code PNG. */
  public TotpQrCodeImage generateQrCodeImage(String accountName) {
    TotpSeed seed = findSeedOrThrow(accountName);
    QrData qrData = buildQrData(accountName, seed.secret());
    try {
      byte[] image = qrGenerator.generate(qrData);
      log.info("TOTP | QR enrollment image rendered | accountName={}", accountName);
      return new TotpQrCodeImage(image, qrGenerator.getImageMimeType());
    } catch (QrGenerationException e) {
      throw new TotpQrGenerationException("Failed to render the enrollment QR code", e);
    }
  }

  private TotpSeed findSeedOrThrow(String accountName) {
    TotpSeed seed = seedRepository.findByAccountName(accountName);
    if (seed == null) {
      throw new TotpAccountNotFoundException(accountName);
    }
    return seed;
  }

  /** The time step inside the accepted window whose code equals {@code code}, or empty if there is none. */
  private OptionalLong findMatchingTimeStep(String secret, String code) {
    long current = currentTimeStep();
    for (long step = current - ALLOWED_DRIFT_STEPS; step <= current + ALLOWED_DRIFT_STEPS; step++) {
      if (sameCode(codeAt(secret, step), code)) {
        return OptionalLong.of(step);
      }
    }
    return OptionalLong.empty();
  }

  /** Compares in constant time, so the response time says nothing about how many digits were right. */
  private static boolean sameCode(String expected, String actual) {
    return MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.US_ASCII), actual.getBytes(StandardCharsets.US_ASCII));
  }

  private long currentTimeStep() {
    return timeProvider.getTime() / PERIOD_SECONDS;
  }

  private String codeAt(String secret, long timeStep) {
    try {
      return codeGenerator.generate(secret, timeStep);
    } catch (CodeGenerationException e) {
      throw new CodeGenerationFailedException("Failed to compute the TOTP code", e);
    }
  }

  private QrData buildQrData(String accountName, String secret) {
    return new QrData.Builder()
        .label(accountName)
        .secret(secret)
        .issuer(ISSUER)
        .algorithm(HashingAlgorithm.SHA1)
        .digits(DIGITS)
        .period(PERIOD_SECONDS)
        .build();
  }
}
