package com.gitwallaby.novelreader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * 部品: 話と文に分けた青空文庫の作品を、端末の中に置いておく(次から、取り直しも分け直しもしないで開く)。
 * 小説サイトの作品は置かない。
 */
final class Library {
    /** 分け方(aozora.js)や、控えに入れる物を変えたら上げる。古い控えは使わず、端末の中のページから分け直す。2=段落の始まりを足した */
    private static final int FORMAT = 2;

    private final File dir;

    Library(File dir) {
        this.dir = dir;
    }

    /** o: key, title, author, info, chapters[{title, show[], say[], heads[]}]。say は、show と同じ文なら空 */
    static Book book(JSONObject o) throws JSONException {
        JSONArray chapters = o.getJSONArray("chapters");
        List<Book.Chapter> list = new ArrayList<Book.Chapter>();
        for (int i = 0; i < chapters.length(); i++) {
            JSONObject c = chapters.getJSONObject(i);
            JSONArray show = c.getJSONArray("show");
            JSONArray say = c.getJSONArray("say");
            String[] s = new String[show.length()];
            String[] r = new String[s.length];
            for (int k = 0; k < s.length; k++) {
                s[k] = show.getString(k);
                String read = say.getString(k);
                r[k] = read.length() == 0 ? s[k] : read;
            }
            Book.Chapter chapter = new Book.Chapter(c.optString("title", ""), r, s);
            chapter.heads = heads(c);
            list.add(chapter);
        }
        Book b = new Book(o.getString("key"), o.optString("title", ""), list);
        b.author = o.optString("author", "");
        b.info = o.optString("info", "");
        return b;
    }

    /** 段落の最初の文の番号。入っていなければ null */
    static int[] heads(JSONObject o) throws JSONException {
        Object a = o.opt("heads");
        if (!(a instanceof JSONArray)) return null;
        JSONArray h = (JSONArray) a;
        int[] r = new int[h.length()];
        for (int i = 0; i < r.length; i++) r[i] = Integer.parseInt(h.getString(i));
        return r;
    }

    void save(JSONObject o) {
        String key = o.optString("key", "");
        if (!Fetcher.allowed(key)) return;
        Json.put(o, "format", FORMAT);
        File to = Fetcher.file(dir, key, ".json");
        File part = new File(to.getPath() + ".part");
        dir.mkdirs();
        try {
            FileOutputStream out = new FileOutputStream(part);
            try {
                out.write(o.toString().getBytes("UTF-8"));
            } finally {
                out.close();
            }
            if (!part.renameTo(to)) part.delete();
        } catch (IOException e) {
            part.delete();
        }
    }

    /** 無い・古い・壊れているときは null */
    Book open(String key) {
        if (!Fetcher.allowed(key)) return null;
        File f = Fetcher.file(dir, key, ".json");
        if (f.length() == 0) return null;
        try {
            InputStream in = new FileInputStream(f);
            try {
                ByteArrayOutputStream o = new ByteArrayOutputStream((int) f.length() + 1);
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                JSONObject work = new JSONObject(o.toString("UTF-8"));
                return work.optInt("format", 0) == FORMAT && key.equals(work.optString("key", "")) ? book(work) : null;
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return null;
        }
    }

    void remove(String key) {
        if (!Fetcher.allowed(key)) return;
        Fetcher.file(dir, key, ".json").delete();
        Fetcher.file(dir, key, ".html").delete();
    }
}
