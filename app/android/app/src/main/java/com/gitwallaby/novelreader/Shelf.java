package com.gitwallaby.novelreader;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** 部品: 本棚。作品ごとに、題名・続きの場所・進み・最後に読んだ時刻だけを覚える(本文は入れない) */
final class Shelf {
    private static final String WORK = "work:";
    private static final String GONE = "gone:";

    private final SharedPreferences prefs;

    Shelf(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    void put(Book b, long at) {
        prefs.edit().putString(WORK + WorkId.of(b.key), Json.of(
                "key", b.key,
                "kind", WorkId.kind(b.key),
                "title", b.title,
                "author", b.author,
                "chapter", b.chapter,
                "chapters", b.chapterCount(),
                "where", b.chapterTitle(),
                "sentence", b.sentence,
                "count", b.sentenceCount(),
                "done", b.done(),
                "total", b.total(),
                "at", at).toString()).apply();
    }

    /** 新しく読んだ順 */
    JSONArray list() {
        List<JSONObject> all = new ArrayList<JSONObject>();
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            if (!e.getKey().startsWith(WORK)) continue;
            JSONObject o = Json.object(String.valueOf(e.getValue()));
            if (o.optString("key", "").length() == 0) continue;
            Json.put(o, "id", e.getKey().substring(WORK.length()));
            all.add(o);
        }
        Collections.sort(all, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                return Long.compare(b.optLong("at", 0), a.optLong("at", 0));
            }
        });
        JSONArray r = new JSONArray();
        for (JSONObject o : all) r.put(o);
        return r;
    }

    /** 本棚ができる前に読んだ青空文庫の作品(続きの場所だけが残っているもの) */
    JSONArray unknown() {
        JSONArray r = new JSONArray();
        Map<String, ?> all = prefs.getAll();
        for (String k : all.keySet()) {
            if (!k.startsWith(Bookmarks.POS)) continue;
            String key = k.substring(Bookmarks.POS.length());
            if (Fetcher.allowed(key) && !all.containsKey(WORK + key) && !all.containsKey(GONE + key)) r.put(key);
        }
        return r;
    }

    /** 自分で外した作品。昔の記録から勝手に戻さない */
    void forget(String id) {
        prefs.edit().remove(WORK + id).apply();
        if (Fetcher.allowed(id)) prefs.edit().putBoolean(GONE + id, true).apply();
    }
}
