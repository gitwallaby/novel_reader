package com.gitwallaby.novelreader;

/** 部品: 眠るまでのタイマー(Android に依存しない)。時間がきても、読んでいる文は最後まで読む */
final class Sleep {
    static final String OFF = "off";
    static final String MINUTES = "min";
    static final String CHAPTER = "end";

    private String mode = OFF;
    private long until = 0;

    void set(String newMode, int minutes, long now) {
        if (MINUTES.equals(newMode) && minutes > 0) {
            mode = MINUTES;
            until = now + minutes * 60000L;
        } else {
            mode = CHAPTER.equals(newMode) ? CHAPTER : OFF;
        }
    }

    void clear() {
        mode = OFF;
    }

    String mode() {
        return mode;
    }

    /** 残りの秒。時間のタイマーでなければ 0 */
    int left(long now) {
        return MINUTES.equals(mode) ? (int) Math.max(0, (until - now + 999) / 1000) : 0;
    }

    /** 時間がきた */
    boolean due(long now) {
        return MINUTES.equals(mode) && now >= until;
    }

    /** 話の終わりで止める */
    boolean atChapterEnd() {
        return CHAPTER.equals(mode);
    }
}
