package com.gitwallaby.novelreader;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.webkit.ValueCallback;

/**
 * 部品: 次の話へ進む役。『次へ』は、1話を読み終えてから、そのサイト自身のリンクを1回だけ押す
 * (先読み・巡回はしない。読み上げ中は、前の切り替えから15秒以上あける)。
 */
final class SiteTurner implements Player.Follower, Player.Returner {
    private static final long WAIT_BEFORE = 2000;
    private static final long MIN_GAP = 15000;
    private static final long LOAD_LIMIT = 30000;

    private final SiteView view;
    private final Player player;
    private final Handler main = new Handler(Looper.getMainLooper());
    private long lastTurn = 0;

    SiteTurner(SiteView view, Player player) {
        this.view = view;
        this.player = player;
    }

    /** 待っている分を取り消す */
    void cancel() {
        main.removeCallbacksAndMessages(null);
    }

    /** 読み終えた(または『次の話』などを押した)。どのスレッドから呼んでもよい */
    @Override
    public void turn(int ticket, String key) {
        go(ticket, key, true);
    }

    /** 聴いている間に『前の話』を押した */
    @Override
    public void turnBack(int ticket, String key) {
        go(ticket, key, false);
    }

    private void go(final int ticket, final String key, final boolean forward) {
        main.post(new Runnable() {
            @Override
            public void run() {
                final String from = key.substring(Book.WEB.length());
                // 読み上げている話のページを開いたままでなければ、勝手に押さない
                if (!view.showing(from)) {
                    player.followFailed(ticket, "end");
                    return;
                }
                long since = SystemClock.elapsedRealtime() - lastTurn;
                // 止めたまま『次の文』『前の文』を押したときは、待たせず1回押す
                long wait = player.playing() ? Math.max(WAIT_BEFORE, MIN_GAP - since) : Math.max(0, WAIT_BEFORE - since);
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!player.waiting(ticket)) return;
                        if (!view.showing(from)) {
                            player.followFailed(ticket, "end");
                            return;
                        }
                        press(forward, new ValueCallback<String>() {
                            @Override
                            public void onReceiveValue(String value) {
                                if ("true".equals(value)) await(ticket, from, SystemClock.elapsedRealtime() + LOAD_LIMIT);
                                else player.followFailed(ticket, "end");
                            }
                        });
                    }
                }, wait);
            }
        });
    }

    /** 止まっているときに最後で『次のページ』や『次の話』を押した: サイトの『次へ』を押すだけ */
    @Override
    public void step(String key) {
        once(key, true);
    }

    /** 止まっているときの『前の話』: サイトの『前へ』を押すだけ */
    @Override
    public void stepBack(String key) {
        once(key, false);
    }

    private void once(final String key, final boolean forward) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (view.showing(key.substring(Book.WEB.length())) && SystemClock.elapsedRealtime() - lastTurn > WAIT_BEFORE) {
                    press(forward, null);
                }
            }
        });
    }

    private void press(boolean forward, final ValueCallback<String> then) {
        lastTurn = SystemClock.elapsedRealtime();
        view.press(forward, new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                if (then != null) then.onReceiveValue(value);
            }
        });
    }

    /** 次の話が開くのを待って取り出す */
    private void await(final int ticket, final String from, final long limit) {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!view.open() || !player.waiting(ticket)) return;
                if (SystemClock.elapsedRealtime() > limit) {
                    player.followFailed(ticket, "web");
                    return;
                }
                if (!view.loaded() || from.equals(view.url())) {
                    await(ticket, from, limit);
                    return;
                }
                view.read(new SiteView.Got() {
                    @Override
                    public void got(Book b) {
                        if (b == null || b.key.equals(Book.WEB + from)) await(ticket, from, limit);
                        else player.follow(ticket, b);
                    }
                });
            }
        }, 700);
    }
}
