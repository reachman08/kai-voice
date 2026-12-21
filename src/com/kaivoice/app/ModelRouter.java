package com.kaivoice.app;

/**
 * 8.3 모델 분산: 전사와 에이전트를 서로 다른 무료 모델로 나눠
 * 한쪽 모델이 한도(429)나 서버 바쁨(503)에 걸려도 다른 모델로
 * 바로 전환해 계속 동작하게 한다. 호출 횟수를 줄이는 게 아니라
 * 모델별 한도를 나눠 쓰는 방식이다.
 *
 * 모델마다 쿨다운 종료 시각과 이유(429/503/404)를 따로 기록한다.
 * 모든 모델이 쿨다운 중일 때만 전체 쿨다운으로 본다.
 * Android에 의존하지 않는 순수 로직이라 단위 테스트로 검증한다.
 */
public final class ModelRouter {

    public static final int KIND_NONE = 0;
    public static final int KIND_QUOTA = 429;
    public static final int KIND_BUSY = 503;
    public static final int KIND_UNAVAILABLE = 404;

    /** 503은 잠깐만 쉬고 다른 모델로 간다. */
    public static final long BUSY_COOLDOWN_MS = 20_000L;
    /** 모델이 이 키에서 안 되면(404) 오래 건너뛴다. */
    public static final long UNAVAILABLE_COOLDOWN_MS = 30L * 60L * 1000L;

    private final String[] models;
    private final ApiCooldown[] cooldowns;
    private final int[] kinds;

    public ModelRouter(String... models) {
        this.models = models.clone();
        this.cooldowns = new ApiCooldown[models.length];
        this.kinds = new int[models.length];
        for (int i = 0; i < models.length; i++) {
            cooldowns[i] = new ApiCooldown();
            kinds[i] = KIND_NONE;
        }
    }

    public int size() { return models.length; }

    public String model(int index) { return models[index]; }

    public int indexOf(String model) {
        for (int i = 0; i < models.length; i++) {
            if (models[i].equals(model)) return i;
        }
        return -1;
    }

    /** primary 먼저, 나머지는 순서대로. 전환 후보 순서다. */
    public int[] candidateOrder(int primaryIndex) {
        int[] order = new int[models.length];
        order[0] = primaryIndex;
        int n = 1;
        for (int i = 0; i < models.length; i++) {
            if (i != primaryIndex) order[n++] = i;
        }
        return order;
    }

    public synchronized long remainingMs(int index, long nowMs) {
        long left = cooldowns[index].remainingMs(nowMs);
        if (left <= 0L) kinds[index] = KIND_NONE;
        return left;
    }

    public synchronized boolean available(int index, long nowMs) {
        return remainingMs(index, nowMs) <= 0L;
    }

    public synchronized int kind(int index, long nowMs) {
        return remainingMs(index, nowMs) > 0L ? kinds[index] : KIND_NONE;
    }

    public synchronized long untilMs(int index) {
        return cooldowns[index].untilMs();
    }

    /**
     * 실패 기록. 이미 더 긴 쿨다운이 있으면 줄이지 않는다.
     * 이유(kind)는 새로 건 쿨다운이 실제로 더 길 때만 바꾼다.
     */
    public synchronized long recordFailure(int index, int kind,
                                           long durationMs, long nowMs) {
        long before = cooldowns[index].untilMs();
        long until = cooldowns[index].start(nowMs, durationMs);
        if (until > before || kinds[index] == KIND_NONE) {
            kinds[index] = kind;
        }
        return until;
    }

    /** 앱 재시작 뒤 저장해 둔 모델별 쿨다운 복원. */
    public synchronized void restore(int index, long savedUntilMs,
                                     int kind, long nowMs) {
        if (savedUntilMs > nowMs) {
            cooldowns[index].restore(savedUntilMs, nowMs);
            if (kinds[index] == KIND_NONE) kinds[index] = kind;
        }
    }

    public synchronized void clear() {
        for (int i = 0; i < models.length; i++) {
            cooldowns[i].clear();
            kinds[i] = KIND_NONE;
        }
    }

    /** 모든 모델이 쿨다운 중인지. 이때만 전체 쿨다운이다. */
    public synchronized boolean allCooling(long nowMs) {
        for (int i = 0; i < models.length; i++) {
            if (available(i, nowMs)) return false;
        }
        return models.length > 0;
    }

    /** 가장 먼저 풀리는 모델까지 남은 시간. 쓸 수 있는 모델이 있으면 0. */
    public synchronized long earliestRemainingMs(long nowMs) {
        long best = Long.MAX_VALUE;
        for (int i = 0; i < models.length; i++) {
            long left = remainingMs(i, nowMs);
            if (left <= 0L) return 0L;
            if (left < best) best = left;
        }
        return best == Long.MAX_VALUE ? 0L : best;
    }

    /** 가장 먼저 풀리는 모델의 쿨다운 이유. 쓸 수 있으면 KIND_NONE. */
    public synchronized int earliestKind(long nowMs) {
        long best = Long.MAX_VALUE;
        int bestKind = KIND_NONE;
        for (int i = 0; i < models.length; i++) {
            long left = remainingMs(i, nowMs);
            if (left <= 0L) return KIND_NONE;
            if (left < best) {
                best = left;
                bestKind = kinds[i];
            }
        }
        return bestKind;
    }
}
