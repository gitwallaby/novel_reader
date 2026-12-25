package com.gitwallaby.novelreader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 青空文庫の作品のページ(XHTML)だけを端末に取ってくる。1度取った作品は端末の中の控えを使う。
 * 取りに行くのは、利用者が『読み込む』で指定した1ページだけ。
 */
final class Fetcher {
    private static final int MAX = 8 * 1024 * 1024;
    private static final Pattern ALLOWED =
            Pattern.compile("^https://www\\.aozora\\.gr\\.jp/cards/\\d+/files/\\d+_\\d+\\.html$");

    private Fetcher() {}

    static boolean allowed(String url) {
        return url != null && ALLOWED.matcher(url).matches();
    }

    /** その作品の控えの置き場所 */
    static File file(File dir, String url, String ext) {
        return new File(dir, name(url) + ext);
    }

    /** onlyKept=端末の中の控えだけを使い、取りに行かない */
    static String html(File dir, String url, boolean onlyKept) throws IOException {
        if (!allowed(url)) throw new IOException("青空文庫の作品のアドレスではありません");
        File cache = file(dir, url, ".html");
        byte[] body;
        if (cache.length() > 0) {
            InputStream in = new FileInputStream(cache);
            try {
                body = readAll(in);
            } finally {
                in.close();
            }
        } else if (onlyKept) {
            throw new IOException("控えがありません");
        } else {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "novel_reader (personal reader app)");
            try {
                if (c.getResponseCode() != 200) throw new IOException("取得できません: " + c.getResponseCode());
                InputStream in = c.getInputStream();
                try {
                    body = readAll(in);
                } finally {
                    in.close();
                }
            } finally {
                c.disconnect();
            }
            dir.mkdirs();
            FileOutputStream out = new FileOutputStream(cache);
            try {
                out.write(body);
            } finally {
                out.close();
            }
        }
        return decode(body);
    }

    /** 青空文庫は Shift_JIS。ページに UTF-8 と書いてあれば UTF-8 */
    static String decode(byte[] body) {
        String head = new String(body, 0, Math.min(body.length, 1500), Charset.forName("ISO-8859-1"));
        Matcher m = Pattern.compile("(?i)(charset|encoding)\\s*=\\s*[\"']?utf-8").matcher(head);
        return new String(body, Charset.forName(m.find() ? "UTF-8" : "windows-31j"));
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            o.write(buf, 0, n);
            if (o.size() > MAX) throw new IOException("大きすぎます");
        }
        return o.toByteArray();
    }

    private static String name(String url) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(url.getBytes("UTF-8"));
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 12; i++) s.append(String.format("%02x", d[i] & 0xff));
            return s.toString();
        } catch (Exception e) {
            return Integer.toHexString(url.hashCode());
        }
    }
}
