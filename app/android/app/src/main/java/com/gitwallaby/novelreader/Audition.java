package com.gitwallaby.novelreader;

import java.io.File;

/**
 * 部品: 声の試し聴きと、読み始め・読み終わりの音を1回だけ鳴らす。出力先の決まりは読み上げと同じ(鳴らすのは Speaker だけ)。
 * start と end は、持ち主(Player)の鍵の中から呼ぶ。
 */
final class Audition {
    /** 持ち主(Player)に頼むこと */
    interface Host {
        void stop(String why);

        void changed();
    }

    private final Object lock;
    private final Host host;
    private final Run run;
    private final Speech speech;
    private final Speaker speaker;
    private final Routes routes;
    private final Focus focus;
    private final Style style;
    private boolean active = false;

    Audition(Object lock, Host host, Run run, Speech speech, Speaker speaker, Routes routes, Focus focus, Style style) {
        this.lock = lock;
        this.host = host;
        this.run = run;
        this.speech = speech;
        this.speaker = speaker;
        this.routes = routes;
        this.focus = focus;
        this.style = style;
    }

    boolean active() {
        return active;
    }

    /** 鳴らしている最中だったら終わりにして true */
    boolean end() {
        boolean was = active;
        active = false;
        return was;
    }

    /** say=読ませる字(null なら読み始めの音と読み終わりの音) */
    void start(final String say, String engine, String voice, float pitch, final float rate) {
        routes.remember();
        if (routes.pick() == null) {
            run.reason = "no_output";
            host.changed();
            return;
        }
        if (!focus.take()) {
            run.reason = "focus";
            host.changed();
            return;
        }
        run.reason = "";
        active = true;
        final int my = run.next();
        if (say != null) speech.use(engine, voice, pitch);
        new Thread(new Runnable() {
            @Override
            public void run() {
                sample(my, say, rate);
            }
        }, "nv-play").start();
    }

    private void sample(final int my, String say, float r) {
        Speaker.Session session = new Speaker.Session() {
            @Override
            public boolean alive() {
                return run.current(my);
            }

            @Override
            public void routeLost() {
                host.stop("route");
            }
        };
        String bad = null;
        if (say == null) {
            // 聞き比べられるように、読み始めの音、読み終わりの音の順
            for (File f : new File[] { style.startSound(), style.endSound() }) {
                if (f != null && bad == null && run.current(my)) bad = speaker.play(f, session);
            }
        } else {
            Wanted wanted = new Wanted() {
                @Override
                public boolean still() {
                    return run.current(my);
                }
            };
            Speech.Job job = null;
            if (speech.ready(wanted)) {
                synchronized (lock) {
                    if (run.current(my)) job = speech.make(say, r, null);
                }
            }
            if (job != null && speech.await(job, wanted)) {
                bad = speaker.play(job.file, session);
                speech.forget(job);
            } else {
                bad = "tts";
            }
        }
        synchronized (lock) {
            if (!run.current(my)) return;
            active = false;
            focus.drop();
            style.apply(speech);
            if (bad != null) run.reason = bad;
            host.changed();
        }
    }
}
