package com.gitwallaby.novelreader;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.WindowManager;

/**
 * 部品: 最近使ったアプリの一覧に、アプリの中身を映さない(Android の FLAG_SECURE。初めはオン)。
 * オンの間は、画面の撮影・録画と、テレビなどへの映し出しもできない。
 */
final class Shield {
    private static final String KEY = "secure";

    private Shield() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("nv", Context.MODE_PRIVATE);
    }

    static boolean on(Context c) {
        return prefs(c).getBoolean(KEY, true);
    }

    /** 覚えている選択を、画面に効かせる(画面側のスレッドから呼ぶ) */
    static void apply(Activity a) {
        if (on(a)) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    static void set(Activity a, boolean on) {
        prefs(a).edit().putBoolean(KEY, on).apply();
        apply(a);
    }
}
