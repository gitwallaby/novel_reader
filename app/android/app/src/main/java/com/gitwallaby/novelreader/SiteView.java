package com.gitwallaby.novelreader;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.View;
import android.view.ViewConfiguration;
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
import androidx.core.content.ContextCompat;

/**
 * 小説サイトをそのまま表示する、アプリの中のブラウザ。画面(index.html)の本文の場所に重ねて置く。
 * ページは加工しない。サイト側へアプリの機能は一切見せない(JavaScript の橋渡しを足さない)。
 * 読み上げる文は、表示中のページから端末の中だけで取り出し(SiteScript)、保存も送信もしない。
 * 次の話へ進むのは SiteTurner。『非表示』は、上に無地の板をかぶせるだけ。ページを待つ間は SiteWait を重ねる。
 */
final class SiteView {
    interface Listener {
        /** ページが開き終わった */
        void onPage(String url, boolean canBack, boolean canForward);

        /** 戻るボタンで、これ以上戻れない */
        void onLeave();

        /** 手でなぞって動かした */
        void onDrag();

        /** 本文の文を1回押した */
        void onTap(String url, int sentence);
    }

    /** 取り出しの結果。取れないときは null */
    interface Got {
        void got(Book book);
    }

    /** 文の番号の答え。無ければ -1 */
    interface Found {
        void found(int sentence);
    }

    private final AppCompatActivity activity;
    private final View appView;
    private final Player player;
    private final Listener listener;
    private final SiteScript script;
    private final SiteTurner turner;
    private final SiteOpener opener;
    private final SiteTouch touch;
    private final OnBackPressedCallback back;

    private FrameLayout frame;
    private WebView web;
    private View cover;
    private SiteWait waiting;
    private float left, top;

    SiteView(AppCompatActivity activity, View appView, Player player, Listener listener) {
        this.activity = activity;
        this.appView = appView;
        this.player = player;
        this.listener = listener;
        script = new SiteScript(activity);
        turner = new SiteTurner(this, player);
        opener = new SiteOpener(this);
        touch = new SiteTouch(ViewConfiguration.get(activity).getScaledTouchSlop(), new SiteTouch.Use() {
            @Override
            public void dragged() {
                SiteView.this.listener.onDrag();
            }

            @Override
            public void tapped(float fx, float fy) {
                pick(fx, fy);
            }
        });
        back = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                if (web != null && web.canGoBack()) web.goBack();
                else SiteView.this.listener.onLeave();
            }
        };
        activity.getOnBackPressedDispatcher().addCallback(activity, back);
    }

    /** 画面で登録してあるサイトのホスト名(開くたびに画面から届く) */
    private static volatile String[] added = new String[0];

    static void allow(String[] hosts) {
        added = hosts;
    }

    static boolean allowedHost(Uri u) {
        if (u == null || !"https".equals(u.getScheme()) || u.getHost() == null) return false;
        String h = u.getHost();
        if (within(h, "syosetu.com") || within(h, "kakuyomu.jp")) return true;
        for (String base : added) if (base.indexOf('.') > 0 && within(h, base)) return true;
        return false;
    }

    /** そのホストか、その下のホスト */
    private static boolean within(String host, String base) {
        return host.equals(base) || host.endsWith("." + base);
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
        web.setOnTouchListener(touch);
        web.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int x, int y, int oldX, int oldY) {
                touch.scrolled();
            }
        });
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
            public void onPageStarted(WebView view, String url, Bitmap icon) {
                await(SiteWait.PAGE, true);
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                await(SiteWait.PAGE, false);
                // 年齢の確認など、頼んだ話と違うページが開いたら、そのページを見せる
                if (!opener.wants(clean(url))) await(SiteWait.OPEN, false);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                await(SiteWait.PAGE, false);
                listener.onPage(clean(url), view.canGoBack(), view.canGoForward());
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                listener.onPage(clean(url), view.canGoBack(), view.canGoForward());
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                destroy();
                listener.onLeave();
                return true;
            }
        });
        waiting = new SiteWait(activity);
        cover = new View(activity);
        cover.setClickable(true);
        cover.setVisibility(View.GONE);
        frame.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        frame.addView(cover, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        frame.addView(waiting.view, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        ((ViewGroup) appView.getParent()).addView(frame, new ViewGroup.LayoutParams(1, 1));
        frame.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                place();
            }
        });
        player.setFollower(turner);
    }

    void open(String url, boolean hidden) {
        appear(hidden);
        if (!there(url)) load(url);
        else listener.onPage(clean(web.getUrl()), web.canGoBack(), web.canGoForward());
    }

    /** そのサイトを開いたままなら、前に見ていたページのままにする。サイトの中の1か所を登録した場合は、その下にいるときだけ */
    private boolean there(String top) {
        Uri now = web.getUrl() == null ? null : Uri.parse(web.getUrl());
        Uri want = Uri.parse(top);
        if (now == null || now.getHost() == null || want.getHost() == null) return false;
        String host = want.getHost().startsWith("www.") ? want.getHost().substring(4) : want.getHost();
        if (!within(now.getHost(), host)) return false;
        String path = want.getPath();
        return path == null || path.length() <= 1 || clean(web.getUrl()).startsWith(top);
    }

    /** 前に読んでいた話のページを開いて、本文を取り出す */
    void resume(String url, boolean hidden, final Got got) {
        appear(hidden);
        await(SiteWait.OPEN, true);
        if (!showing(url)) load(url);
        else listener.onPage(url, web.canGoBack(), web.canGoForward());
        opener.read(url, new Got() {
            @Override
            public void got(Book book) {
                await(SiteWait.OPEN, false);
                got.got(book);
            }
        });
    }

    private void load(String url) {
        await(SiteWait.PAGE, true);
        web.loadUrl(url);
    }

    private void await(int why, boolean on) {
        if (waiting != null) waiting.set(why, on);
    }

    /** となりの話を待っている間(on)は、読み込み中を見せる */
    void turning(boolean on) {
        await(SiteWait.TURN, on);
    }

    private void appear(boolean hidden) {
        create();
        opener.cancel();
        await(SiteWait.OPEN, false);
        hidden(hidden);
        frame.setVisibility(View.VISIBLE);
        back.setEnabled(true);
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
        if (cover == null) return;
        cover.setBackgroundColor(ContextCompat.getColor(activity, R.color.nr_bg));
        cover.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** 目次の一覧を重ねている間は、ページを隠して(大きさは変えない)、端末の『戻る』も一覧に渡す */
    void away(boolean on) {
        if (frame == null || frame.getVisibility() == View.GONE) return;
        frame.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        back.setEnabled(!on);
    }

    void close() {
        opener.cancel();
        back.setEnabled(false);
        if (frame != null) frame.setVisibility(View.GONE);
    }

    void back() {
        if (web != null && web.canGoBack()) web.goBack();
    }

    /** 戻ったのを取り消す */
    void forward() {
        if (web != null && web.canGoForward()) web.goForward();
    }

    String url() {
        return web == null ? "" : clean(web.getUrl());
    }

    void destroy() {
        player.setFollower(null);
        back.setEnabled(false);
        turner.cancel();
        opener.cancel();
        if (frame != null) {
            ViewGroup parent = (ViewGroup) frame.getParent();
            if (parent != null) parent.removeView(frame);
            frame.removeAllViews();
        }
        if (web != null) web.destroy();
        if (waiting != null) waiting.cancel();
        waiting = null;
        frame = null;
        web = null;
        cover = null;
    }

    // ---- ページの様子と操作(取り出しと次の話で使う) ----

    boolean open() {
        return web != null;
    }

    boolean loaded() {
        return web != null && web.getProgress() >= 100;
    }

    /** そのアドレスのページを開いたままか */
    boolean showing(String from) {
        return web != null && from.equals(url());
    }

    /** 表示中の話を取り出す。小説サイトでなければ null */
    void read(Got got) {
        if (web == null || !allowedHost(web.getUrl() == null ? null : Uri.parse(web.getUrl()))) {
            got.got(null);
            return;
        }
        script.read(web, got);
    }

    void press(boolean forward, ValueCallback<String> then) {
        script.press(web, forward, then);
    }

    /** 画面に出ているか */
    boolean visible() {
        return web != null && frame != null && frame.getVisibility() == View.VISIBLE;
    }

    /** 表示中のページで、次の話・前の話へ(読み上げていないとき) */
    void step(boolean forward) {
        if (!visible()) return;
        if (forward) turner.step(Book.WEB + url());
        else turner.stepBack(Book.WEB + url());
    }

    /** 押した所が本文の字なら、その文を知らせる */
    private void pick(float fx, float fy) {
        if (!visible() || cover.getVisibility() == View.VISIBLE) return;
        final String page = url();
        script.at(web, fx, fy, number(new Found() {
            @Override
            public void found(int sentence) {
                if (sentence >= 0 && showing(page)) listener.onTap(page, sentence);
            }
        }));
    }

    /** 手で動かしてずれているときに、読み始める文。now=いまの文(表示中のページを読んでいなければ -1) */
    void seen(int now, boolean low, Found found) {
        if (!visible()) found.found(-1);
        else script.seen(web, now, low, number(found));
    }

    private static ValueCallback<String> number(final Found found) {
        return new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                int n;
                try {
                    n = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    n = -1;
                }
                found.found(n);
            }
        };
    }

    /** 読んでいる文を画面の真ん中(low なら一番下)へ。読んでいる話のページを開いているときだけ */
    void focus(String from, int sentence, boolean low) {
        if (visible() && showing(from)) script.show(web, sentence, low);
    }
}
