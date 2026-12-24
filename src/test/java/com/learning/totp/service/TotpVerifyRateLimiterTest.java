package com.learning.totp.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learning.totp.exception.TotpRateLimitExceededException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class TotpVerifyRateLimiterTest {

  private static final String ACCOUNT = "alice@example.com";

  private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
  private final TotpVerifyRateLimiter limiter = new TotpVerifyRateLimiter(clock);

  @Test
  void allowsAttemptsUpToTheLimitAndBlocksTheNext() {
    useAllAttempts();

    assertBlocked(ACCOUNT);
  }

  @Test
  void countsEachAccountSeparately() {
    useAllAttempts();

    assertAllowed("bob@example.com");
  }

  @Test
  void aResetClearsTheHistory() {
    useAllAttempts();
    limiter.reset(ACCOUNT);

    assertAllowed(ACCOUNT);
  }

  @Test
  void attemptsOutsideTheWindowDoNotCount() {
    useAllAttempts();
    clock.advance(Duration.ofMinutes(TotpVerifyRateLimiter.WINDOW_MINUTES).plusSeconds(1));

    assertAllowed(ACCOUNT);
  }

  @Test
  void aBlockedAttemptDoesNotExtendTheBlock() {
    useAllAttempts();
    clock.advance(Duration.ofMinutes(TotpVerifyRateLimiter.WINDOW_MINUTES).minusSeconds(1));
    assertBlocked(ACCOUNT);
    clock.advance(Duration.ofSeconds(2));

    assertAllowed(ACCOUNT);
  }

  private void useAllAttempts() {
    for (int i = 0; i < TotpVerifyRateLimiter.MAX_ATTEMPTS; i++) {
      limiter.recordAttempt(ACCOUNT);
    }
  }

  private void assertAllowed(String accountName) {
    assertThatCode(() -> limiter.recordAttempt(accountName)).doesNotThrowAnyException();
  }

  private void assertBlocked(String accountName) {
    assertThatThrownBy(() -> limiter.recordAttempt(accountName)).isInstanceOf(TotpRateLimitExceededException.class);
  }

  /** A {@link Clock} whose instant can be advanced mid-test. */
  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration step) {
      now = now.plus(step);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
