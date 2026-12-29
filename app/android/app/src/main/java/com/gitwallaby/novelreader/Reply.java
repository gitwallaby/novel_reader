package com.gitwallaby.novelreader;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import java.util.List;
import org.json.JSONArray;

/** 部品: 画面(index.html)へ渡す返事の形をつくる */
final class Reply {
    private Reply() {}

    /** 読み上げの今の状態 */
    static JSObject state(Player player) {
        JSObject o = new JSObject();
        synchronized (player) {
            Book b = player.book();
            o.put("key", b == null ? "" : b.key);
            o.put("title", b == null ? "" : b.title);
            o.put("where", b == null ? "" : b.chapterTitle());
            o.put("chapter", b == null ? 0 : b.chapter);
            o.put("sentence", b == null ? 0 : b.sentence);
            o.put("count", b == null ? 0 : b.sentenceCount());
            o.put("chapters", b == null ? 0 : b.chapterCount());
            int[] heads = b == null ? null : b.heads();
            if (heads != null) {
                JSArray a = new JSArray();
                for (int h : heads) a.put(h);
                o.put("heads", a);
            }
            o.put("playing", player.playing());
            o.put("reason", player.reason());
            o.put("waiting", player.turning());
            o.put("marked", player.marked());
            o.put("sleep", player.sleepMode());
            o.put("sleepLeft", player.sleepLeft());
        }
        return o;
    }

    static JSObject outputs(Player player) {
        JSArray a = new JSArray();
        for (Routes.Out out : player.outputs()) {
            JSObject o = new JSObject();
            o.put("key", out.key);
            o.put("name", out.name);
            o.put("kind", out.kind);
            o.put("connected", out.connected);
            o.put("allowed", out.allowed);
            a.put(o);
        }
        JSObject r = new JSObject();
        r.put("list", a);
        return r;
    }

    /** 開いている作品の題名・目次・いまの話の文。青空文庫だけ(小説サイトの文は渡さない) */
    static JSObject work(Player player) {
        JSObject r = new JSObject();
        synchronized (player) {
            r.put("state", state(player));
            Book b = player.book();
            if (b == null || b.web()) return r;
            JSObject w = new JSObject();
            w.put("key", b.key);
            w.put("title", b.title);
            w.put("author", b.author);
            w.put("info", b.info);
            JSArray toc = new JSArray();
            for (int i = 0; i < b.chapterCount(); i++) toc.put(b.titleAt(i));
            w.put("toc", toc);
            r.put("work", w);
            r.put("text", text(b, b.chapter));
        }
        return r;
    }

    static JSObject text(Book b, int chapter) {
        JSObject o = new JSObject();
        JSArray show = new JSArray();
        if (b != null) for (String s : b.show(chapter)) show.put(s);
        o.put("key", b == null ? "" : b.key);
        o.put("chapter", chapter);
        o.put("show", show);
        return o;
    }

    /** 読み方の辞書。work は、作品を開いていなければ入れない */
    static JSObject words(Player player) {
        JSObject o = new JSObject();
        o.put("common", player.words(false));
        JSONArray work = player.words(true);
        if (work != null) o.put("work", work);
        return o;
    }

    static JSObject voices(List<String[]> engines, List<String> voices, String standard) {
        JSArray e = new JSArray();
        for (String[] x : engines) {
            JSObject o = new JSObject();
            o.put("id", x[0]);
            o.put("name", x[1]);
            e.put(o);
        }
        JSArray v = new JSArray();
        for (String x : voices) v.put(x);
        JSObject r = new JSObject();
        r.put("engines", e);
        r.put("voices", v);
        r.put("standard", standard);
        return r;
    }

    /** 本棚・履歴・しおり */
    static JSObject lists(Player player) {
        final JSObject o = new JSObject();
        player.records(new Player.Use() {
            @Override
            public void use(Notebook n) {
                o.put("works", n.shelf.list());
                o.put("history", n.history.list());
                o.put("marks", n.marks.list());
                o.put("old", n.shelf.unknown());
            }
        });
        return o;
    }
}
