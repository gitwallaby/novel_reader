package com.gitwallaby.novelreader;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

/** 部品: 最近の履歴。話ごとに1件、新しい順に100件まで(本文は入れない) */
final class History {
    private static final String NAME = "history";
    private static final int MAX = 100;

    private final SharedPreferences prefs;
    private JSONArray list;

    History(SharedPreferences prefs) {
        this.prefs = prefs;
        list = Json.array(prefs.getString(NAME, "[]"));
    }

    void note(Book b, long at) {
        JSONArray next = new JSONArray();
        next.put(Json.of(
                "key", b.key,
                "kind", WorkId.kind(b.key),
                "title", b.title,
                "chapter", b.chapter,
                "chapters", b.chapterCount(),
                "where", b.chapterTitle(),
                "sentence", b.sentence,
                "at", at));
        for (int i = 0; i < list.length() && next.length() < MAX; i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null || (b.key.equals(o.optString("key", "")) && b.chapter == o.optInt("chapter", 0))) continue;
            next.put(o);
        }
        list = next;
        prefs.edit().putString(NAME, list.toString()).apply();
    }

    JSONArray list() {
        return list;
    }
}
