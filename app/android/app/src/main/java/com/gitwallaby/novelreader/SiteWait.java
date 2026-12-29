package com.gitwallaby.novelreader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.core.content.ContextCompat;

/** 部品: サイトのページを待っている間に重ねる『読み込み中』。待つわけが1つでも残っている間だけ見せる(画面側のスレッドから呼ぶ) */
final class SiteWait {
    /** ページを開いている */
    static final int PAGE = 1;
    /** 続きから聴く話の本文を待っている */
    static final int OPEN = 2;
    /** 読み終わって、となりの話を待っている */
    static final int TURN = 4;
    /** ページが開き終わった知らせが来ないとき、これより長くは隠さない */
    private static final long LIMIT = 30000;

    final View view;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int why = 0;

    SiteWait(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(ContextCompat.getColor(c, R.color.nr_bg));
        // 下のページを、待っている間に押せないようにする
        box.setClickable(true);
        TextView text = new TextView(c);
        text.setText("読み込み中");
        text.setTextColor(ContextCompat.getColor(c, R.color.nr_sub));
        text.setGravity(Gravity.CENTER);
        box.addView(new ProgressBar(c), wrap());
        box.addView(text, wrap());
        box.setVisibility(View.GONE);
        view = box;
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    void set(int reason, boolean on) {
        why = on ? why | reason : why & ~reason;
        if (reason == PAGE) {
            main.removeCallbacksAndMessages(null);
            if (on) {
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        set(PAGE, false);
                    }
                }, LIMIT);
            }
        }
        int want = why == 0 ? View.GONE : View.VISIBLE;
        if (view.getVisibility() != want) view.setVisibility(want);
    }

    void cancel() {
        main.removeCallbacksAndMessages(null);
    }
}
