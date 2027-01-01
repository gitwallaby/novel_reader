package com.gitwallaby.novelreader;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** ページのアドレス → どの作品か(Android に依存しない)。小説サイトは、話が違っても同じ作品にまとめる(画面の Num.id と同じ) */
final class WorkId {
    static final String AOZORA = "aozora";
    static final String NAROU = "narou";
    static final String KAKUYOMU = "kakuyomu";
    static final String OTHER = "web";

    private static final Pattern NAROU_PAGE = Pattern.compile("^https://([a-z0-9]+)\\.syosetu\\.com/(n[0-9]+[a-z]+)(/.*)?$");
    private static final Pattern KAKUYOMU_PAGE = Pattern.compile("^https://kakuyomu\\.jp/works/([0-9]+)(/.*)?$");
    /** 追加したサイト: 最後が番号のアドレスは、その手前が同じなら同じ作品 */
    private static final Pattern NUMBERED_PAGE = Pattern.compile("^https://([^/?#]+/(?:[^/?#]+/)+)[0-9]+(\\.html?)?/?$");

    private WorkId() {}

    static String of(String key) {
        if (!key.startsWith(Book.WEB)) return key;
        String url = key.substring(Book.WEB.length());
        Matcher n = NAROU_PAGE.matcher(url);
        if (n.matches()) return NAROU + ":" + n.group(1) + "/" + n.group(2);
        Matcher k = KAKUYOMU_PAGE.matcher(url);
        if (k.matches()) return KAKUYOMU + ":" + k.group(1);
        Matcher p = NUMBERED_PAGE.matcher(url);
        if (p.matches()) return "page:" + p.group(1);
        return key;
    }

    static String kind(String key) {
        if (!key.startsWith(Book.WEB)) return AOZORA;
        String id = of(key);
        if (id.startsWith(NAROU + ":")) return NAROU;
        if (id.startsWith(KAKUYOMU + ":")) return KAKUYOMU;
        return OTHER;
    }
}
