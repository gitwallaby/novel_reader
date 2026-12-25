package com.gitwallaby.novelreader;

import android.content.SharedPreferences;

/** 部品: 続きの位置を作品ごとに覚える */
final class Bookmarks {
    private final SharedPreferences prefs;

    Bookmarks(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    void restore(Book b) {
        String saved = prefs.getString("pos:" + b.key, "");
        int i = saved.indexOf(',');
        if (i > 0) {
            try {
                b.moveTo(Integer.parseInt(saved.substring(0, i)), Integer.parseInt(saved.substring(i + 1)));
            } catch (NumberFormatException e) {
                b.moveTo(0, 0);
            }
        }
        // 小説サイトの話を読み終えたまま開き直したときは、最初から
        if (b.web() && b.sentence >= b.sentenceCount() - 1) b.moveTo(0, 0);
    }

    void save(Book b) {
        if (b != null) prefs.edit().putString("pos:" + b.key, b.chapter + "," + b.sentence).apply();
    }
}
