package com.gitwallaby.novelreader;

import android.content.SharedPreferences;

/** 部品: 読んだ記録のまとめ役。続きの場所(Bookmarks)・本棚(Shelf)・履歴(History)・しおり(Marks) */
final class Notebook {
    final Shelf shelf;
    final History history;
    final Marks marks;
    private final Bookmarks places;
    private String noted = "";

    Notebook(SharedPreferences prefs) {
        places = new Bookmarks(prefs);
        shelf = new Shelf(prefs);
        history = new History(prefs);
        marks = new Marks(prefs);
    }

    /** 作品を開いた。resume=本棚などから続きを聴く */
    void opened(Book b, boolean resume) {
        places.restore(b, resume);
        shelf.put(b, now());
    }

    /** 前に読んだ作品を、読んだ時刻は変えずに本棚へ足す */
    void learned(Book b, long at) {
        places.restore(b, false);
        shelf.put(b, at);
    }

    void moved(Book b, boolean playing) {
        places.save(b);
        shelf.put(b, now());
        if (playing && !noted.equals(spot(b))) heard(b);
    }

    /** 聴き始めた・止めた */
    void heard(Book b) {
        noted = spot(b);
        history.note(b, now());
    }

    private static String spot(Book b) {
        return b.chapter + " " + b.key;
    }

    private static long now() {
        return System.currentTimeMillis();
    }
}
