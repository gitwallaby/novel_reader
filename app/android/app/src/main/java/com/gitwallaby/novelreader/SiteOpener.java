package com.gitwallaby.novelreader;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** 部品: 本棚などから選んだ1ページが開き終わるのを待って、本文を取り出す(開くのは、押したときの1回だけ) */
final class SiteOpener {
    private static final long STEP = 700;
    private static final long LIMIT = 30000;

    private final SiteView view;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int serial = 0;
    private String wanted = "";

    SiteOpener(SiteView view) {
        this.view = view;
    }

    void cancel() {
        serial++;
        wanted = "";
        main.removeCallbacksAndMessages(null);
    }

    /** いま待っているページか */
    boolean wants(String url) {
        return url.equals(wanted);
    }

    /** 取れなければ null を渡す。途中でやめたら何も渡さない */
    void read(String url, SiteView.Got got) {
        cancel();
        wanted = url;
        await(serial, url, SystemClock.elapsedRealtime() + LIMIT, got);
    }

    private void await(final int my, final String url, final long limit, final SiteView.Got got) {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (my != serial || !view.open()) return;
                if (SystemClock.elapsedRealtime() > limit) {
                    got.got(null);
                    return;
                }
                if (!view.loaded() || !view.showing(url)) {
                    await(my, url, limit, got);
                    return;
                }
                view.read(new SiteView.Got() {
                    @Override
                    public void got(Book b) {
                        if (my != serial) return;
                        if (b == null) await(my, url, limit, got);
                        else got.got(b);
                    }
                });
            }
        }, STEP);
    }
}
