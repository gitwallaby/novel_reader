package com.gitwallaby.novelreader;

/**
 * 部品: 読み上げの番号と状態。操作のたびに番号を進め、古い番号の流れは何もしない。
 * 番号を進めるのは、持ち主(Player)の鍵の中だけ。
 */
final class Run {
    volatile boolean playing = false;
    volatile int gen = 0;
    /** 止まった理由(""=自分で止めた) */
    volatile String reason = "";

    int next() {
        return ++gen;
    }

    boolean current(int my) {
        return my == gen;
    }

    boolean alive(int my) {
        return playing && my == gen;
    }
}
