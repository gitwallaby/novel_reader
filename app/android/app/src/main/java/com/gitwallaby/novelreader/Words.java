package com.gitwallaby.novelreader;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 部品: 読み方の辞書。『この作品だけ』(作品ごと)と『全作品共通』の2つ。
 * 読み上げる字にだけ当てる(画面の字は変えない)。同じ語があれば『この作品だけ』が勝つ。長い語から先に当てる。
 */
final class Words {
    private static final String COMMON = "dict";
    private static final int MAX = 500;
    private static final int WORD = 40;
    private static final int READING = 80;

    private final SharedPreferences prefs;
    /** いま当てている組(作り直しを避ける) */
    private String cachedFor = null;
    private List<String[]> cached;

    Words(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    private static String name(String work) {
        return work == null ? COMMON : COMMON + ":" + work;
    }

    /** work=作品の番号(WorkId)。null は『全作品共通』 */
    JSONArray list(String work) {
        return Json.array(prefs.getString(name(work), "[]"));
    }

    /** 足す・直す(from=直す前の語)。reading が空なら消す */
    void put(String work, String word, String reading, String from) {
        String w = cut(word, WORD);
        String r = cut(reading, READING);
        String old = from == null ? "" : from.trim();
        JSONArray next = new JSONArray();
        if (w.length() > 0 && r.length() > 0) next.put(Json.of("w", w, "r", r));
        JSONArray now = list(work);
        for (int i = 0; i < now.length() && next.length() < MAX; i++) {
            JSONObject o = now.optJSONObject(i);
            if (o == null) continue;
            String had = o.optString("w", "");
            if (!had.equals(w) && !had.equals(old)) next.put(o);
        }
        prefs.edit().putString(name(work), next.toString()).apply();
        cachedFor = null;
    }

    private static String cut(String s, int max) {
        String t = s == null ? "" : s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private List<String[]> pairs(String work) {
        if (work.equals(cachedFor)) return cached;
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (JSONArray a : new JSONArray[] { list(null), list(work) }) {
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && o.optString("w", "").length() > 0) m.put(o.optString("w", ""), o.optString("r", ""));
            }
        }
        List<String[]> l = new ArrayList<String[]>();
        for (Map.Entry<String, String> e : m.entrySet()) l.add(new String[] { e.getKey(), e.getValue() });
        Collections.sort(l, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                return b[0].length() - a[0].length();
            }
        });
        cachedFor = work;
        cached = l;
        return l;
    }

    /** 読み上げる字に辞書を当てる(置き換えた所は、もう一度は置き換えない) */
    String apply(String work, String text) {
        List<String[]> l = pairs(work);
        if (l.isEmpty() || text.length() == 0) return text;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length();) {
            String[] hit = null;
            for (String[] p : l) {
                if (text.startsWith(p[0], i)) {
                    hit = p;
                    break;
                }
            }
            if (hit == null) {
                out.append(text.charAt(i++));
            } else {
                out.append(hit[1]);
                i += hit[0].length();
            }
        }
        return out.toString();
    }

    /** 会話と地の文に分けたものにも当てる(分けた後なので、会話の見分けは変わらない) */
    List<Talk.Part> apply(String work, List<Talk.Part> parts) {
        if (parts == null || pairs(work).isEmpty()) return parts;
        List<Talk.Part> out = new ArrayList<Talk.Part>();
        for (Talk.Part p : parts) out.add(new Talk.Part(apply(work, p.text), p.talk));
        return out;
    }
}
