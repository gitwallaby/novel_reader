package com.gitwallaby.novelreader;

import android.os.Handler;
import java.util.ArrayList;
import java.util.List;

/** 部品: 状態と出力先の変化を、聞いている相手(画面の窓口・通知)へ知らせる */
final class Listeners {
    private final Object lock;
    private final Handler main;
    private final List<Player.Listener> all = new ArrayList<Player.Listener>();

    Listeners(Object lock, Handler main) {
        this.lock = lock;
        this.main = main;
    }

    void add(Player.Listener l) {
        synchronized (lock) {
            if (!all.contains(l)) all.add(l);
        }
    }

    void remove(Player.Listener l) {
        synchronized (lock) {
            all.remove(l);
        }
    }

    void state() {
        tell(false);
    }

    void outputs() {
        tell(true);
    }

    private void tell(final boolean outputs) {
        main.post(new Runnable() {
            @Override
            public void run() {
                List<Player.Listener> copy;
                synchronized (lock) {
                    copy = new ArrayList<Player.Listener>(all);
                }
                for (Player.Listener l : copy) {
                    if (outputs) l.onOutputs();
                    else l.onState();
                }
            }
        });
    }
}
