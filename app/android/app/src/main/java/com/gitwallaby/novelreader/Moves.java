package com.gitwallaby.novelreader;

/** 部品: ページ・話・文の移動。読み上げ中は、移った先から読み直す。持ち主(Player)の鍵の中から呼ぶ */
final class Moves {
    /** 持ち主(Player)に頼むこと */
    interface Host {
        Book book();

        /** いまの場所から読み直す */
        void restart();

        void changed();
    }

    private final Host host;
    private final Run run;
    private final Episodes episodes;
    private final Reading reading;
    private final Speech speech;
    private final Speaker speaker;
    private final Notebook notebook;

    Moves(Host host, Run run, Episodes episodes, Reading reading, Speech speech, Speaker speaker, Notebook notebook) {
        this.host = host;
        this.run = run;
        this.episodes = episodes;
        this.reading = reading;
        this.speech = speech;
        this.speaker = speaker;
        this.notebook = notebook;
    }

    void nextPage() {
        Book book = host.book();
        if (book == null) return;
        int was = book.chapter;
        if (book.nextPage()) {
            if (run.playing && book.chapter != was) reading.announce = true;
            moved();
        } else if (run.playing) {
            // いまの音を止めて、次の話へ(すでに待っていれば何もしない)
            if (!episodes.pending() && episodes.can(book)) {
                hushAll();
                episodes.atEnd(run.gen, book);
                host.changed();
            }
        } else if (episodes.can(book)) {
            episodes.step(book.key, true);
        }
    }

    void prevPage() {
        Book book = host.book();
        if (book != null && book.prevPage()) moved();
    }

    /** 次の文(dir>0)・前の文(dir<0)を1つだけ。話の端では、次の話の最初の文・前の話の最後の文へ */
    void sentence(int dir) {
        Book book = host.book();
        if (book == null) return;
        boolean next = dir > 0;
        int was = book.chapter;
        if (next ? book.advance() : book.retreat()) {
            if (run.playing && next && book.chapter != was) reading.announce = true;
            moved();
        } else if (episodes.can(book) && (next || episodes.canGoBack()) && !episodes.pending()) {
            if (run.playing) hushAll();
            episodes.ask(run.gen, book.key, next, !next);
            host.changed();
        }
    }

    /** from=画面を手で動かしたときの基準の文(-1 なら いまの文)。そこから1つ進む・戻る */
    void sentence(int dir, int from) {
        Book book = host.book();
        if (book == null) return;
        if (from >= 0) {
            int to = from + (dir > 0 ? 1 : -1);
            if (to >= 0 && to < book.sentenceCount()) {
                jump(book.chapter, to);
                return;
            }
            jump(book.chapter, from);
        }
        sentence(dir);
    }

    /** 次の話(dir>0)・前の話(dir<0) */
    void chapter(int dir) {
        Book book = host.book();
        if (book == null) return;
        if (book.web()) {
            if (!episodes.connected()) return;
            boolean next = dir > 0;
            if (!next && !episodes.canGoBack()) return;
            if (!run.playing) {
                episodes.step(book.key, next);
            } else if (!episodes.pending()) {
                hushAll();
                episodes.ask(run.gen, book.key, next, false);
                host.changed();
            }
            return;
        }
        int to = book.chapterToward(dir);
        if (to < 0) {
            if (dir > 0) return;
            to = book.chapter;
        }
        book.moveTo(to, 0);
        reading.announce = run.playing;
        moved();
    }

    void jump(int c, int s) {
        Book book = host.book();
        if (book == null) return;
        book.moveTo(c, s);
        moved();
    }

    /** 番号を進めて、いまの音と音声作りを止める */
    private void hushAll() {
        run.next();
        speaker.hush();
        speech.drop();
    }

    private void moved() {
        episodes.clear();
        notebook.moved(host.book(), run.playing);
        if (run.playing) host.restart();
        host.changed();
    }
}
