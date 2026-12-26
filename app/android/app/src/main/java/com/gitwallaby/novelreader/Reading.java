package com.gitwallaby.novelreader;

import android.os.SystemClock;
import java.io.File;
import java.util.List;

/**
 * 部品: 読み上げの流れ。いまの文を音にして鳴らし、次の文へ進む。1回の流れは1つの番号(Run)で、番号が変わったら終わる。
 * 鳴らすのは Speaker だけ(出力先の確認は Speaker がする)。
 */
final class Reading {
    /** 持ち主(Player)に頼むこと */
    interface Host {
        Book book();

        void stop(String why);

        /** 話の終わりで次の話を頼む。頼んだ(待っている)なら true */
        boolean turnPage(int my);

        void changed();
    }

    private final Object lock;
    private final Host host;
    private final Run run;
    private final Speech speech;
    private final Speaker speaker;
    private final Words words;
    private final Sleep sleep;
    private final Notebook notebook;
    private final Style style;

    /** 次に読む前に、読み始めの音を1回鳴らす */
    boolean announce = false;

    Reading(Object lock, Host host, Run run, Speech speech, Speaker speaker, Words words, Sleep sleep, Notebook notebook,
            Style style) {
        this.lock = lock;
        this.host = host;
        this.run = run;
        this.speech = speech;
        this.speaker = speaker;
        this.words = words;
        this.sleep = sleep;
        this.notebook = notebook;
        this.style = style;
    }

    void start(final int my) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                loop(my);
            }
        }, "nv-play").start();
    }

    private void loop(final int my) {
        Wanted wanted = new Wanted() {
            @Override
            public boolean still() {
                return run.alive(my);
            }
        };
        Speaker.Session session = new Speaker.Session() {
            @Override
            public boolean alive() {
                return run.alive(my);
            }

            @Override
            public void routeLost() {
                host.stop("route");
            }
        };
        if (!speech.ready(wanted)) {
            if (run.alive(my)) host.stop("tts");
            return;
        }
        String end = "end";
        while (run.alive(my)) {
            String say;
            String next = null;
            List<Talk.Part> parts;
            List<Talk.Part> nextParts = null;
            float r;
            File sound = null;
            synchronized (lock) {
                if (!run.alive(my)) return;
                if (sleep.due(SystemClock.elapsedRealtime())) {
                    end = "sleep";
                    break;
                }
                Book book = host.book();
                String id = WorkId.of(book.key);
                say = words.apply(id, book.current());
                parts = style.talk && say.length() > 0 ? words.apply(id, book.parts(book.chapter, book.sentence)) : null;
                int[] n = book.following(book.chapter, book.sentence);
                if (n != null) {
                    next = words.apply(id, book.sayAt(n[0], n[1]));
                    if (style.talk) nextParts = words.apply(id, book.parts(n[0], n[1]));
                }
                r = style.rate;
                if (announce && style.starting()) sound = style.startSound();
                announce = false;
            }
            // 音声作りを先に頼んでから、読み始めの音を鳴らす(音のあとの待ちを短くする)
            Speech.Job job = null;
            if (say.length() > 0) {
                job = synth(say, r, parts, my);
                if (next != null && next.length() > 0) synth(next, r, nextParts, my);
            }
            if (sound != null && !ring(sound, session, my)) return;
            if (say.length() > 0) {
                boolean made = job != null && speech.await(job, wanted);
                if (!made && parts != null && run.alive(my)) {
                    // 声を分けて作れない端末では、1つの声で読む
                    job = synth(say, r, null, my);
                    made = job != null && speech.await(job, wanted);
                }
                if (!made) {
                    if (run.alive(my)) host.stop("tts");
                    return;
                }
                String bad = speaker.play(job.file, session);
                speech.forget(job);
                if (bad != null) {
                    if (run.alive(my)) host.stop(bad);
                    return;
                }
            }
            // 話の最後まで読んだら、読み終わりの音(次の話へ進む前に)
            File ending = null;
            synchronized (lock) {
                if (!run.alive(my)) return;
                Book book = host.book();
                int[] n = book.following(book.chapter, book.sentence);
                if ((n == null || n[0] != book.chapter) && style.ending()) ending = style.endSound();
            }
            if (ending != null && !ring(ending, session, my)) return;
            synchronized (lock) {
                if (!run.alive(my)) return;
                Book book = host.book();
                int was = book.chapter;
                if (!book.advance()) {
                    if (sleep.atChapterEnd()) end = "sleep";
                    else if (host.turnPage(my)) return;
                    break;
                }
                notebook.moved(book, true);
                if (book.chapter != was) announce = true;
                host.changed();
                if (sleep.atChapterEnd() && book.chapter != was) {
                    end = "sleep";
                    break;
                }
            }
        }
        if (run.alive(my)) host.stop(end);
    }

    /** 短い音を最後まで鳴らす。止まった・操作されたら false */
    private boolean ring(File sound, Speaker.Session session, int my) {
        String bad = speaker.play(sound, session);
        if (bad != null) {
            if (run.alive(my)) host.stop(bad);
            return false;
        }
        return run.alive(my);
    }

    /** 止めた後や操作の後の古い流れには、音声ファイル作りを頼ませない */
    private Speech.Job synth(String say, float r, List<Talk.Part> parts, int my) {
        synchronized (lock) {
            return run.alive(my) ? speech.make(say, r, parts) : null;
        }
    }
}
