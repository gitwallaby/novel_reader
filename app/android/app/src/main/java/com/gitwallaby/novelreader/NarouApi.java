package com.gitwallaby.novelreader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * なろうデベロッパーの公式 API で、開いている作品の題名と話数だけを聞く。初めは使わない設定。
 * 本文は扱わない。同じ作品は、アプリが動いている間(長くても1日)は聞き直さない。
 */
final class NarouApi {
    static final class Info {
        String title;
        int episodes;
        long at;
    }

    private static final long KEEP = 24 * 60 * 60 * 1000L;
    private static final long GAP = 3000;
    private static final Pattern PAGE = Pattern.compile("^https://ncode\\.syosetu\\.com/(n[0-9]+[a-z]+)(/.*)?$");
    private static final Map<String, Info> cache = new HashMap<String, Info>();
    private static long last = 0;

    private NarouApi() {}

    /** 作品のページでなければ null */
    static synchronized Info info(String url) throws Exception {
        Matcher m = PAGE.matcher(url == null ? "" : url);
        if (!m.matches()) return null;
        String code = m.group(1);
        Info old = cache.get(code);
        if (old != null && System.currentTimeMillis() - old.at < KEEP) return old;
        long wait = last + GAP - System.currentTimeMillis();
        if (wait > 0) Thread.sleep(wait);
        last = System.currentTimeMillis();
        HttpURLConnection c = (HttpURLConnection) new URL(
                "https://api.syosetu.com/novelapi/api/?out=json&of=t-ga&ncode=" + code).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "novel_reader (personal reader app)");
        String body;
        try {
            if (c.getResponseCode() != 200) throw new IOException("取得できません: " + c.getResponseCode());
            InputStream in = c.getInputStream();
            try {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0 && o.size() < 100000) o.write(buf, 0, n);
                body = o.toString("UTF-8");
            } finally {
                in.close();
            }
        } finally {
            c.disconnect();
        }
        JSONArray a = new JSONArray(body);
        if (a.length() < 2) return null;
        JSONObject w = a.getJSONObject(1);
        Info i = new Info();
        i.title = w.optString("title", "");
        i.episodes = w.optInt("general_all_no", 0);
        i.at = System.currentTimeMillis();
        cache.put(code, i);
        return i;
    }
}
