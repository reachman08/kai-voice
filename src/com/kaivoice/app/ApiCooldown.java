package com.kaivoice.app;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 8.3: Gemini 무료 한도(HTTP 429) 쿨다운 상태.
 *
 * 한도를 넘었을 때 재시도를 반복하면 호출만 더 쌓여 한도 회복이
 * 늦어지고, 명령이 반복 실행되는 것처럼 보인다. 그래서 429를 한 번
 * 받으면 서버가 알려준 시간(없으면 60초) 동안 API 호출 자체를
 * 금지하고, 그 동안은 기기 내 음성 인식으로 간단한 로컬 명령만
 * 처리한다. 남은 시간은 말풍선으로 보여준다.
 *
 * 이 클래스는 Android에 의존하지 않는 순수 로직이라 단위 테스트로
 * 검증할 수 있다. 실제 게이트는 GeminiClient.postGenerate에 있다.
 */
public final class ApiCooldown {

    public static final long DEFAULT_MS = 60_000L;
    public static final long MIN_MS = 5_000L;
    public static final long MAX_MS = 30L * 60L * 1000L;

    private long untilMs = 0L;

    /** 쿨다운이 끝나기까지 남은 시간(ms). 끝났으면 0. */
    public synchronized long remainingMs(long nowMs) {
        if (untilMs <= nowMs) {
            untilMs = 0L;
            return 0L;
        }
        return untilMs - nowMs;
    }

    public synchronized boolean active(long nowMs) {
        return remainingMs(nowMs) > 0L;
    }

    public synchronized long untilMs() {
        return untilMs;
    }

    /**
     * 쿨다운 시작. 이미 더 긴 쿨다운이 걸려 있으면 줄이지 않는다
     * (짧은 재시도 안내로 남은 시간을 앞당기지 않기 위해서다).
     * 돌려주는 값은 쿨다운이 끝나는 시각(ms)이다.
     */
    public synchronized long start(long nowMs, long durationMs) {
        long clamped = clamp(durationMs);
        long candidate = nowMs + clamped;
        if (candidate > untilMs) untilMs = candidate;
        return untilMs;
    }

    /** 앱을 다시 켰을 때 저장해 둔 종료 시각을 복원한다. */
    public synchronized void restore(long savedUntilMs, long nowMs) {
        if (savedUntilMs > nowMs && savedUntilMs > untilMs) {
            untilMs = savedUntilMs;
        }
    }

    public synchronized void clear() {
        untilMs = 0L;
    }

    static long clamp(long durationMs) {
        if (durationMs <= 0L) return DEFAULT_MS;
        if (durationMs < MIN_MS) return MIN_MS;
        if (durationMs > MAX_MS) return MAX_MS;
        return durationMs;
    }

    private static final Pattern RETRY_DELAY_FIELD = Pattern.compile(
            "retryDelay\"\\s*:\\s*\"([0-9]+(?:\\.[0-9]+)?)s\"");
    private static final Pattern RETRY_IN_TEXT = Pattern.compile(
            "(?:retry|try again) in ([0-9]+(?:\\.[0-9]+)?)s",
            Pattern.CASE_INSENSITIVE);

    /**
     * 429 응답에서 기다릴 시간을 읽는다.
     * 우선순위: Retry-After 헤더(초) > 본문 retryDelay > 본문
     * "Please retry in Ns" > 기본 60초.
     */
    public static long parseRetryDelayMs(String detail,
                                         String retryAfterHeader) {
        if (retryAfterHeader != null) {
            try {
                double sec = Double.parseDouble(retryAfterHeader.trim());
                if (sec > 0) return clamp(Math.round(sec * 1000.0));
            } catch (NumberFormatException ignored) {
                // 날짜 형식 Retry-After는 읽지 않고 본문/기본값으로 간다.
            }
        }
        if (detail != null) {
            Matcher m = RETRY_DELAY_FIELD.matcher(detail);
            if (m.find()) {
                return clamp(Math.round(
                        Double.parseDouble(m.group(1)) * 1000.0));
            }
            m = RETRY_IN_TEXT.matcher(detail);
            if (m.find()) {
                return clamp(Math.round(
                        Double.parseDouble(m.group(1)) * 1000.0));
            }
        }
        return DEFAULT_MS;
    }

    /** 안내 시간이 없으면 fallbackMs를 쓴다 (503 등). */
    public static long parseRetryDelayMsOr(String detail,
                                           String retryAfterHeader,
                                           long fallbackMs) {
        long parsed = parseRetryDelayMs(detail, retryAfterHeader);
        boolean found = (retryAfterHeader != null
                && !retryAfterHeader.trim().isEmpty())
                || (detail != null
                    && (RETRY_DELAY_FIELD.matcher(detail).find()
                        || RETRY_IN_TEXT.matcher(detail).find()));
        return found ? parsed : clamp(fallbackMs);
    }

    /** 남은 시간을 한국어로: "45초", "2분", "2분 10초" (올림). */
    public static String formatRemainingKo(long remainingMs) {
        long sec = Math.max(1L, (remainingMs + 999L) / 1000L);
        if (sec < 60L) return sec + "초";
        long min = sec / 60L;
        long rest = sec % 60L;
        return rest == 0L ? min + "분" : min + "분 " + rest + "초";
    }
}
