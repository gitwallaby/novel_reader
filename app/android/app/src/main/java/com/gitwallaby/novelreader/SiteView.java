package com.gitwallaby.novelreader;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * 小説サイトをそのまま表示する、アプリの中のブラウザ。画面(index.html)の本文の場所に重ねて置く。
 * ページは加工しない。サイト側へアプリの機能は一切見せない(JavaScript の橋渡しを足さない)。
 * 読み上げる文は、表示中のページから端末の中だけで取り出し、保存も送信もしない。
 * 『次へ』は、1話を読み終えてから、そのサイト自身のリンクを1回だけ押す(先読み・巡回はしない)。
 * 『文字を隠す』は、上に無地の板をかぶせるだけ。
 */
final class SiteView implements Player.Follower {
    interface Listener {
        /** ページが開き終わった */
        void onPage(String url, boolean canBack);

        /** 戻るボタンで、これ以上戻れない */
        void onLeave();
    }

    /** 取り出しの結果。取れないときは null */
    interface Got {
        void got(Book book);
    }

    private static final long WAIT_BEFORE = 2000;
    private static final long MIN_GAP = 15000;
    private static final long LOAD_LIMIT = 30000;

    private final AppCompatActivity activity;
    private final View appView;
    private final Player player;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OnBackPressedCallback back;

    private FrameLayout frame;
    private WebView web;
    private View cover;
    private String script;
    private long lastTurn = 0;
    private float left, top;

    SiteView(AppCompatActivity activity, View appView, Player player, Listener listener) {
        this.activity = activity;
        this.appView = appView;
        this.player = player;
        this.listener = listener;
        back = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                if (web != null && web.canGoBack()) web.goBack();
                else SiteView.this.listener.onLeave();
            }
        };
        activity.getOnBackPressedDispatcher().addCallback(activity, back);
    }

    static boolean allowedHost(Uri u) {
        if (u == null || !"https".equals(u.getScheme()) || u.getHost() == null) return false;
        String h = u.getHost();
        return h.equals("syosetu.com") || h.endsWith(".syosetu.com") || h.equals("kakuyomu.jp") || h.endsWith(".kakuyomu.jp");
    }

    static String clean(String url) {
        if (url == null) return "";
        int i = url.indexOf('#');
        return i < 0 ? url : url.substring(0, i);
    }

    // ---- 表示(すべて画面側のスレッドから呼ぶ) ----

    @SuppressLint("SetJavaScriptEnabled")
    private void create() {
        if (web != null) return;
        frame = new FrameLayout(activity);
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
                if (!request.isForMainFrame() || allowedHost(request.getUrl())) return false;
                // ほかの所へのリンクは、自分で押したときだけ、いつものブラウザで開く
                Uri u = request.getUrl();
                if (request.hasGesture() && ("https".equals(u.getScheme()) || "http".equals(u.getScheme()))) {
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, u));
                    } catch (Exception e) {
                        // 開けるアプリが無ければ何もしない
                    }
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                listener.onPage(clean(url), view.canGoBack());
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                listener.onPage(clean(url), view.canGoBack());
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                destroy();
                listener.onLeave();
                return true;
            }
        });
        cover = new View(activity);
        cover.setBackgroundColor(Color.rgb(0x11, 0x13, 0x1f));
        cover.setClickable(true);
        cover.setVisibility(View.GONE);
        frame.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        frame.addView(cover, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        ((ViewGroup) appView.getParent()).addView(frame, new ViewGroup.LayoutParams(1, 1));
        frame.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                place();
            }
        });
        player.setFollower(this);
    }

    void open(String url, boolean hidden) {
        create();
        cover.setVisibility(hidden ? View.VISIBLE : View.GONE);
        frame.setVisibility(View.VISIBLE);
        back.setEnabled(true);
        // 開いたことがあるサイトなら、前に見ていたページのまま
        Uri now = web.getUrl() == null ? null : Uri.parse(web.getUrl());
        String want = Uri.parse(url).getHost();
        if (now == null || now.getHost() == null || !now.getHost().endsWith(want)) web.loadUrl(url);
        else listener.onPage(clean(web.getUrl()), web.canGoBack());
    }

    /** 画面の本文の場所(端末の点の単位) */
    void rect(float x, float y, int width, int height) {
        if (frame == null) return;
        left = x;
        top = y;
        ViewGroup.LayoutParams p = frame.getLayoutParams();
        if (p.width != width || p.height != height) {
            p.width = Math.max(1, width);
            p.height = Math.max(1, height);
            frame.setLayoutParams(p);
        }
        place();
    }

    private void place() {
        if (frame == null) return;
        frame.setX(appView.getX() + left);
        frame.setY(appView.getY() + top);
    }

    void hidden(boolean on) {
        if (cover != null) cover.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    void close() {
        back.setEnabled(false);
        if (frame != null) frame.setVisibility(View.GONE);
    }

    void back() {
        if (web != null && web.canGoBack()) web.goBack();
    }

    String url() {
        return web == null ? "" : clean(web.getUrl());
    }

    void destroy() {
        player.setFollower(null);
        back.setEnabled(false);
        main.removeCallbacksAndMessages(null);
        if (frame != null) {
            ViewGroup parent = (ViewGroup) frame.getParent();
            if (parent != null) parent.removeView(frame);
            frame.removeAllViews();
        }
        if (web != null) web.destroy();
        frame = null;
        web = null;
        cover = null;
    }

    // ---- 取り出し ----

    private String script() throws IOException {
        if (script == null) {
            InputStream in = activity.getAssets().open("site.js");
            try {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                script = o.toString("UTF-8");
            } finally {
                in.close();
            }
        }
        return script;
    }

    private void run(String expression, ValueCallback<String> cb) {
        try {
            // module を関数の中に作り、開いているページには何も残さない
            web.evaluateJavascript("(function(){var module={exports:{}};\n" + script() + "\nreturn " + expression + ";})()", cb);
        } catch (IOException e) {
            cb.onReceiveValue("null");
        }
    }

    void read(final Got got) {
        if (web == null || !allowedHost(web.getUrl() == null ? null : Uri.parse(web.getUrl()))) {
            got.got(null);
            return;
        }
        run("JSON.stringify(module.exports.read(document,location.href))", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                got.got(book(value));
            }
        });
    }

    private static Book book(String value) {
        try {
            Object s = new JSONTokener(value).nextValue();
            JSONObject o = new JSONObject((String) s);
            if (!o.getBoolean("ok")) return null;
            JSONArray say = o.getJSONArray("say");
            String[] a = new String[say.length()];
            for (int i = 0; i < a.length; i++) a[i] = say.getString(i);
            List<Book.Chapter> list = new ArrayList<Book.Chapter>(
                    Collections.singletonList(new Book.Chapter(o.optString("title", ""), a)));
            return new Book(Book.WEB + o.getString("url"), o.optString("work", ""), list);
        } catch (Exception e) {
            return null;
        }
    }

    // ---- 次の話 ----

    private boolean onPage(String from) {
        return web != null && from.equals(url());
    }

    /** 読み終えた(または最後で『次のページ』を押した)。どのスレッドから呼んでもよい */
    @Override
    public void turn(final int ticket, final String key) {
        main.post(new Runnable() {
            @Override
            public void run() {
                final String from = key.substring(Book.WEB.length());
                // 読み上げている話のページを開いたままでなければ、勝手に押さない
                if (!onPage(from)) {
                    player.followFailed(ticket, "end");
                    return;
                }
                long wait = Math.max(WAIT_BEFORE, lastTurn + MIN_GAP - SystemClock.elapsedRealtime());
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!player.waiting(ticket)) return;
                        if (!onPage(from)) {
                            player.followFailed(ticket, "end");
                            return;
                        }
                        press(new ValueCallback<String>() {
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

    /** 止まっているときに最後で『次のページ』を押した: サイトの『次へ』を押すだけ */
    @Override
    public void step(final String key) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (onPage(key.substring(Book.WEB.length())) && SystemClock.elapsedRealtime() - lastTurn > WAIT_BEFORE) {
                    press(null);
                }
            }
        });
    }

    private void press(final ValueCallback<String> then) {
        lastTurn = SystemClock.elapsedRealtime();
        run("module.exports.next(document,location.href)", new ValueCallback<String>() {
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
                if (web == null || !player.waiting(ticket)) return;
                if (SystemClock.elapsedRealtime() > limit) {
                    player.followFailed(ticket, "web");
                    return;
                }
                if (web.getProgress() < 100 || from.equals(url())) {
                    await(ticket, from, limit);
                    return;
                }
                read(new Got() {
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
