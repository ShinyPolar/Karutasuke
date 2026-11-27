package com.example.karutasuke.entity;

/** Settings chosen in the 暗記 test setup step. Immutable. */
public final class MemorizationConfig {

    public static final int DEFAULT_MEMORIZATION_SECONDS = 900;   // 15 min, like a real match

    private final MemorizationMode mode;
    private final int memorizationSeconds;

    public MemorizationConfig(MemorizationMode mode, int memorizationSeconds) {
        if (memorizationSeconds <= 0) throw new IllegalArgumentException("memorizationSeconds must be > 0");
        this.mode = mode;
        this.memorizationSeconds = memorizationSeconds;
    }

    public MemorizationMode getMode() { return mode; }
    public int getMemorizationSeconds() { return memorizationSeconds; }
}
