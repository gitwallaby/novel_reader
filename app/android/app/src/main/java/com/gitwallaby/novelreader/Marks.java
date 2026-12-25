package com.gitwallaby.novelreader;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

/** 部品: しおり。青空文庫だけ、目印に文の頭を少し添える(小説サイトの文は覚えない) */
final class Marks {
    private static final String NAME = "marks";
    private static final int MAX = 300;
    private static final int HEAD = 40;

    private final SharedPreferences prefs;
    private JSONArray list;

    Marks(SharedPreferences prefs) {
        this.prefs = prefs;
        list = Json.array(prefs.getString(NAME, "[]"));
    }

    /** いまのページにしおりがあるか */
    boolean on(Book b) {
        for (int i = 0; i < list.length(); i++) {
            if (here(list.optJSONObject(i), b)) return true;
        }
        return false;
    }

    private static boolean here(JSONObject o, Book b) {
        return o != null && b.key.equals(o.optString("key", "")) && b.chapter == o.optInt("chapter", 0)
                && b.samePage(o.optInt("sentence", 0));
    }

    /** いまのページにあれば外し、無ければはさむ */
    void toggle(Book b, long at) {
        boolean had = on(b);
        JSONArray next = new JSONArray();
        if (!had) {
            String head = b.showAt(b.chapter, b.sentence);
            next.put(Json.of(
                    "id", String.valueOf(at),
                    "key", b.key,
                    "kind", WorkId.kind(b.key),
                    "title", b.title,
                    "chapter", b.chapter,
                    "chapters", b.chapterCount(),
                    "where", b.chapterTitle(),
                    "sentence", b.sentence,
                    "head", head.length() > HEAD ? head.substring(0, HEAD) : head,
                    "at", at));
        }
        for (int i = 0; i < list.length() && next.length() < MAX; i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && !(had && here(o, b))) next.put(o);
        }
        save(next);
    }

    void remove(String id) {
        JSONArray next = new JSONArray();
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && !id.equals(o.optString("id", ""))) next.put(o);
        }
        save(next);
    }

    private void save(JSONArray next) {
        list = next;
        prefs.edit().putString(NAME, list.toString()).apply();
    }

    JSONArray list() {
        return list;
    }
}
