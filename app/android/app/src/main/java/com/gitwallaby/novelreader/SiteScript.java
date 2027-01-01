package com.gitwallaby.novelreader;

import android.webkit.ValueCallback;
import android.webkit.WebView;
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

/** 部品: 表示中のページで site.js を動かす(本文を取り出す・『次へ』を押す・押した所の文を探す・目次を読む)。ページには何も残さない */
final class SiteScript {
    private final AppCompatActivity activity;
    private String script;

    SiteScript(AppCompatActivity activity) {
        this.activity = activity;
    }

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

    private void run(WebView web, String expression, ValueCallback<String> cb) {
        try {
            // module を関数の中に作り、開いているページには何も残さない
            web.evaluateJavascript("(function(){var module={exports:{}};\n" + script() + "\nreturn " + expression + ";})()", cb);
        } catch (IOException e) {
            cb.onReceiveValue("null");
        }
    }

    void read(WebView web, final SiteView.Got got) {
        run(web, "JSON.stringify(module.exports.read(document,location.href))", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                got.got(book(value));
            }
        });
    }

    /** 目次のページの、話の一覧(JSON の字) */
    void contents(WebView web, ValueCallback<String> cb) {
        run(web, "JSON.stringify(module.exports.contents(document,location.href))", cb);
    }

    /** サイト自身の『次へ』(forward)か『前へ』を1回押す。押せたら "true" */
    void press(WebView web, boolean forward, ValueCallback<String> cb) {
        run(web, "module.exports." + (forward ? "next" : "prev") + "(document,location.href)", cb);
    }

    /** 読んでいる文が画面の真ん中(low なら一番下)に来るように動かす(表示の位置を変えるだけ) */
    void show(WebView web, int sentence, boolean low) {
        run(web, "module.exports.show(window,document,location.href," + sentence + "," + low + ")", null);
    }

    /** 手で動かしてずれているときに読み始める文の番号。index=いまの文(無ければ -1)。ずれていなければ "-1" */
    void seen(WebView web, int index, boolean low, ValueCallback<String> cb) {
        run(web, "module.exports.seen(window,document,location.href," + index + "," + low + ")", cb);
    }

    /** 画面の(fx, fy)にある文の番号。本文の字の上でなければ "-1" */
    void at(WebView web, float fx, float fy, ValueCallback<String> cb) {
        run(web, "module.exports.at(window,document,location.href," + fx + "," + fy + ")", cb);
    }

    private static Book book(String value) {
        try {
            Object s = new JSONTokener(value).nextValue();
            JSONObject o = new JSONObject((String) s);
            if (!o.getBoolean("ok")) return null;
            JSONArray say = o.getJSONArray("say");
            String[] a = new String[say.length()];
            for (int i = 0; i < a.length; i++) a[i] = say.getString(i);
            Book.Chapter chapter = new Book.Chapter(o.optString("title", ""), a);
            chapter.heads = Library.heads(o);
            List<Book.Chapter> list = new ArrayList<Book.Chapter>(Collections.singletonList(chapter));
            return new Book(Book.WEB + o.getString("url"), o.optString("work", ""), list);
        } catch (Exception e) {
            return null;
        }
    }
}
