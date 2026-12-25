package com.gitwallaby.novelreader;

import android.content.SharedPreferences;

/** 部品: 続きの位置を作品ごとに覚える */
final class Bookmarks {
    static final String POS = "pos:";

    private final SharedPreferences prefs;

    Bookmarks(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    /** resume=本棚などから続きを聴くとき */
    void restore(Book b, boolean resume) {
        String saved = prefs.getString(POS + b.key, "");
        int i = saved.indexOf(',');
        if (i > 0) {
            try {
                b.moveTo(Integer.parseInt(saved.substring(0, i)), Integer.parseInt(saved.substring(i + 1)));
            } catch (NumberFormatException e) {
                b.moveTo(0, 0);
            }
        }
        // 小説サイトの話を読み終えたまま開き直したときは、最初から。続きを聴くときは、最後の文から次の話へ
        // 青空文庫の作品を読み終えたあとで続きを聴くときは、最初から
        if (b.web() != resume && b.atEnd()) b.moveTo(0, 0);
    }

    void save(Book b) {
        if (b != null) prefs.edit().putString(POS + b.key, b.chapter + "," + b.sentence).apply();
    }
}
