package com.example.karutasuke.entity;

/** Which 陣 the 暗記 test covers. */
public enum MemorizationMode {
    /** Only your own 陣, which you lay out yourself first. */
    OWN_SIDE,
    /** Only the 敵陣, laid out at random. */
    ENEMY_SIDE,
    /** Both: you lay out your 陣, the 敵陣 is random. */
    BOTH;

    public boolean includesSelf() { return this != ENEMY_SIDE; }

    public boolean includesOpponent() { return this != OWN_SIDE; }

    public boolean includes(Jin jin) { return jin == Jin.SELF ? includesSelf() : includesOpponent(); }
}
