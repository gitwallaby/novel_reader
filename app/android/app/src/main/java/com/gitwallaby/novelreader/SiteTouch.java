package com.gitwallaby.novelreader;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/** 部品: サイトの画面の指の動きを、『なぞった』と『1回押した』に分ける。指の動きは、そのままページにも渡る */
final class SiteTouch implements View.OnTouchListener {
    interface Use {
        void touched();

        void dragged();

        /** fx, fy: 画面の左上が0、右下が1 */
        void tapped(float fx, float fy);
    }

    /** これより長く押したら長押し(数えない) */
    private static final long SHORT = 400;
    /** 流れている画面を止めるために触ったのは、数えない */
    private static final long SETTLE = 300;

    private final Use use;
    /** これより動いたら、なぞった */
    private final float slop;
    private float x, y;
    private long downAt, scrolledAt = -SETTLE;
    private boolean moved, single;

    SiteTouch(float slop, Use use) {
        this.slop = slop;
        this.use = use;
    }

    /** 画面が流れた */
    void scrolled() {
        scrolledAt = SystemClock.elapsedRealtime();
    }

    @Override
    public boolean onTouch(View v, MotionEvent e) {
        use.touched();
        long now = SystemClock.elapsedRealtime();
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            x = e.getX();
            y = e.getY();
            downAt = now;
            moved = false;
            single = now - scrolledAt >= SETTLE;
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            single = false;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (!moved && far(e)) {
                moved = true;
                use.dragged();
            }
        } else if (action == MotionEvent.ACTION_UP) {
            if (moved || far(e)) use.dragged();
            else if (single && now - downAt < SHORT && v.getWidth() > 0 && v.getHeight() > 0) {
                use.tapped(e.getX() / v.getWidth(), e.getY() / v.getHeight());
            }
        }
        return false;
    }

    private boolean far(MotionEvent e) {
        return Math.abs(e.getX() - x) > slop || Math.abs(e.getY() - y) > slop;
    }
}
