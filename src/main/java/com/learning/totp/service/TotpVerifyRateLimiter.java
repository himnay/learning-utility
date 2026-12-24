package com.learning.totp.service;

import com.learning.totp.exception.TotpRateLimitExceededException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * In-memory sliding-window limit for {@code /totp/verify}: a 6-digit code has only a million values, so guessing
 * must be capped. An account gets {@value #MAX_ATTEMPTS} attempts in {@value #WINDOW_MINUTES} minutes, and a correct
 * code resets the count.
 *
 * <p>The attempt is counted before the code is checked. Counting failures afterwards would let any number of
 * parallel guesses through before the first of them is recorded.
 *
 * <p>Per process only: several instances would need a shared store, e.g. Redis.
 */
@Component
public class TotpVerifyRateLimiter {

  static final int MAX_ATTEMPTS = 5;
  static final long WINDOW_MINUTES = 5;

  private final Clock clock;
  private final ConcurrentHashMap<String, Deque<Instant>> attemptsByAccount = new ConcurrentHashMap<>();

  public TotpVerifyRateLimiter() {
    this(Clock.systemUTC());
  }

  TotpVerifyRateLimiter(Clock clock) {
    this.clock = clock;
  }

  /** Counts one attempt, or throws if the account has none left in the current window. */
  public void recordAttempt(String accountName) {
    // compute() runs atomically per key, so parallel requests are counted one after the other.
    attemptsByAccount.compute(
        accountName,
        (account, previous) -> {
          Deque<Instant> attempts = previous == null ? new ArrayDeque<>() : previous;
          Instant now = clock.instant();
          Instant windowStart = now.minus(Duration.ofMinutes(WINDOW_MINUTES));
          while (!attempts.isEmpty() && attempts.peekFirst().isBefore(windowStart)) {
            attempts.pollFirst();
          }
          if (attempts.size() >= MAX_ATTEMPTS) {
            throw new TotpRateLimitExceededException(account);
          }
          attempts.addLast(now);
          return attempts;
        });
  }

  /** Forgets the account's attempts after a correct code. */
  public void reset(String accountName) {
    attemptsByAccount.remove(accountName);
  }
}
