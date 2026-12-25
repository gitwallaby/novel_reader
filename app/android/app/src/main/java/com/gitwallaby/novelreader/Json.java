package com.gitwallaby.novelreader;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** 端末に覚える小さな表(JSON)の読み書き。壊れていたら空として扱う */
final class Json {
    private Json() {}

    /** 名前と値を交互に渡す */
    static JSONObject of(Object... pairs) {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 1 < pairs.length; i += 2) put(o, (String) pairs[i], pairs[i + 1]);
        return o;
    }

    static void put(JSONObject o, String name, Object value) {
        try {
            o.put(name, value);
        } catch (JSONException e) {
            // 数でない数だけで起きる。渡していない
        }
    }

    static JSONObject object(String s) {
        try {
            return new JSONObject(s);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    static JSONArray array(String s) {
        try {
            return new JSONArray(s);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }
}
