package com.gitwallaby.novelreader;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.appcompat.app.AppCompatActivity;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * 部品: 目次を読む役。押されたときに、作品の目次のページを1つだけ、画面に出さないブラウザで開いて、
 * 話の番号・題名・アドレスを読み取り、すぐ閉じる(読み上げているページはそのまま。巡回・まとめ取りはしない)。
 * 読み取ったものは画面の一覧に渡すだけで、端末に保存しない。すべて画面側のスレッドから呼ぶ。
 */
final class SiteToc {
    /** 読み取りの結果(JSON の字)。取れないときは null */
    interface Got {
        void got(String json);
    }

    private static final long STEP = 700;
    private static final long LIMIT = 30000;
    /** 開き終わっても一覧が無いとき、読み直す回数 */
    private static final int TRIES = 4;

    private final AppCompatActivity activity;
    private final SiteScript script;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView web;
    private Got waiting;
    private boolean loaded;
    private int serial = 0;

    SiteToc(AppCompatActivity activity) {
        this.activity = activity;
        script = new SiteScript(activity);
    }

    /** 前の読み取りが残っていれば、やめてから始める */
    void read(String url, Got got) {
        cancel();
        waiting = got;
        loaded = false;
        web = new WebView(activity);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setGeolocationEnabled(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return request.isForMainFrame() && !SiteView.allowedHost(request.getUrl());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                loaded = true;
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                finish(null);
                return true;
            }
        });
        web.loadUrl(url);
        await(serial, SystemClock.elapsedRealtime() + LIMIT, 0);
    }

    void cancel() {
        finish(null);
    }

    private void await(final int my, final long limit, final int tries) {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (my != serial) return;
                final boolean late = SystemClock.elapsedRealtime() > limit;
                if (!loaded && !late) {
                    await(my, limit, tries);
                    return;
                }
                script.contents(web, new ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String value) {
                        if (my != serial) return;
                        String json = text(value);
                        if (!found(json) && tries + 1 < TRIES && !late) await(my, limit, tries + 1);
                        else finish(json);
                    }
                });
            }
        }, STEP);
    }

    /** 返事は、JSON の字をさらに引用符で包んだ形で届く */
    private static String text(String value) {
        try {
            return (String) new JSONTokener(value).nextValue();
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean found(String json) {
        try {
            return new JSONObject(json).getBoolean("ok");
        } catch (Exception e) {
            return false;
        }
    }

    /** 閉じて、待っている相手に1回だけ返す */
    private void finish(String json) {
        serial++;
        main.removeCallbacksAndMessages(null);
        Got got = waiting;
        waiting = null;
        if (web != null) web.destroy();
        web = null;
        if (got != null) got.got(json);
    }
}
