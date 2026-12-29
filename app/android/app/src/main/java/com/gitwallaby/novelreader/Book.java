package com.gitwallaby.novelreader;

import java.util.Arrays;
import java.util.List;

/**
 * 作品の中の現在地を進める計算だけ(Android に依存しない)。
 * 話(chapter)ごとの文の並び。ページ=段落(改行まで)か、数文のまとまり。話の終わりの次は、次の話の最初。
 */
final class Book {
    /** 小説サイトのページから作った作品の目印(後ろはページのアドレス) */
    static final String WEB = "web:";

    static final class Chapter {
        final String title;
        /** 読み上げる字 */
        final String[] say;
        /** 画面に出す字。小説サイトの話には無い(サイトのページをそのまま見せる) */
        final String[] show;
        /** 段落の最初の文の番号(小さい順)。分からなければ null */
        int[] heads;
        private Talk talk;

        Chapter(String title, String[] say) {
            this(title, say, null);
        }

        Chapter(String title, String[] say, String[] show) {
            this.title = title;
            this.say = say;
            this.show = show;
        }

        Talk talk() {
            if (talk == null) talk = new Talk(say);
            return talk;
        }
    }

    final String key;
    final String title;
    String author = "";
    /** 底本などの、作品の情報 */
    String info = "";
    private final Chapter[] chapters;
    int chapter = 0;
    int sentence = 0;
    /** 1ページの区切り。0=段落ごと、1以上=その数の文ごと */
    int pageSize = 3;
    private static final int FALLBACK = 3;

    Book(String key, String title, List<Chapter> list) {
        this.key = key;
        this.title = title;
        this.chapters = list.toArray(new Chapter[0]);
    }

    int chapterCount() {
        return chapters.length;
    }

    boolean web() {
        return key.startsWith(WEB);
    }

    /** いまの話の文の数 */
    int sentenceCount() {
        return chapters.length == 0 ? 0 : chapters[chapter].say.length;
    }

    /** いまの話の、段落の最初の文の番号。分からなければ null */
    int[] heads() {
        return chapters.length == 0 ? null : chapters[chapter].heads;
    }

    String chapterTitle() {
        return chapters.length == 0 ? "" : chapters[chapter].title;
    }

    String titleAt(int c) {
        return chapters[c].title;
    }

    /** その話の、画面に出す字。無ければ空 */
    String[] show(int c) {
        String[] s = c < 0 || c >= chapters.length ? null : chapters[c].show;
        return s == null ? new String[0] : s;
    }

    String showAt(int c, int s) {
        String[] all = show(c);
        return s < 0 || s >= all.length ? "" : all[s];
    }

    /** 作品全体の文の数 */
    int total() {
        int n = 0;
        for (Chapter c : chapters) n += c.say.length;
        return n;
    }

    /** いまの文より前にある文の数 */
    int done() {
        int n = 0;
        for (int c = 0; c < chapter; c++) n += chapters[c].say.length;
        return n + sentence;
    }

    /** 作品の最後の文か */
    boolean atEnd() {
        return following(chapter, sentence) == null;
    }

    /** いまのページの中の文か */
    boolean samePage(int s) {
        return pageStart(s) == pageStart(sentence);
    }

    /** その文を会話と地の文に分けたもの。会話が無ければ null */
    List<Talk.Part> parts(int c, int s) {
        return chapters[c].talk().parts(s);
    }

    String current() {
        if (chapters.length == 0 || sentence >= chapters[chapter].say.length) return "";
        return chapters[chapter].say[sentence];
    }

    /** いまの文の次の文。無ければ null(現在地は変えない)。{話, 文} */
    int[] following(int c, int s) {
        if (chapters.length == 0) return null;
        if (s + 1 < chapters[c].say.length) return new int[] { c, s + 1 };
        for (int n = c + 1; n < chapters.length; n++) {
            if (chapters[n].say.length > 0) return new int[] { n, 0 };
        }
        return null;
    }

    String sayAt(int c, int s) {
        return chapters[c].say[s];
    }

    void moveTo(int c, int s) {
        if (chapters.length == 0) return;
        chapter = Math.max(0, Math.min(c, chapters.length - 1));
        sentence = Math.max(0, Math.min(s, Math.max(0, chapters[chapter].say.length - 1)));
    }

    /** 文のある次の話(dir>0)・前の話(dir<0)の番号。無ければ -1 */
    int chapterToward(int dir) {
        int step = dir > 0 ? 1 : -1;
        for (int c = chapter + step; c >= 0 && c < chapters.length; c += step) {
            if (chapters[c].say.length > 0) return c;
        }
        return -1;
    }

    /** 次の文。話の最後の文なら、次の話の最初の文。無ければ false(現在地は変えない) */
    boolean advance() {
        int[] n = following(chapter, sentence);
        if (n == null) return false;
        chapter = n[0];
        sentence = n[1];
        return true;
    }

    /** 前の文。話の最初の文なら、前の話の最後の文。無ければ false(現在地は変えない) */
    boolean retreat() {
        if (chapters.length == 0) return false;
        if (sentence > 0) {
            sentence--;
            return true;
        }
        int to = chapterToward(-1);
        if (to < 0) return false;
        chapter = to;
        sentence = chapters[to].say.length - 1;
        return true;
    }

    private boolean byParagraph() {
        return pageSize <= 0 && heads() != null && heads().length > 0;
    }

    private int step() {
        return pageSize > 0 ? pageSize : FALLBACK;
    }

    /** その文があるページの、最初の文 */
    private int pageStart(int s) {
        if (!byParagraph()) return s - s % step();
        int i = Arrays.binarySearch(heads(), s);
        if (i >= 0) return s;
        int before = -i - 2;
        return before < 0 ? 0 : heads()[before];
    }

    /** その文より後で、次のページが始まる文。無ければ話の文の数 */
    private int nextStart(int s) {
        if (!byParagraph()) return pageStart(s) + step();
        for (int h : heads()) {
            if (h > s) return h;
        }
        return chapters[chapter].say.length;
    }

    /** 次のページ。話の最後のページなら次の話の最初のページ */
    boolean nextPage() {
        if (chapters.length == 0) return false;
        int n = nextStart(sentence);
        if (n < chapters[chapter].say.length) {
            sentence = n;
            return true;
        }
        for (int c = chapter + 1; c < chapters.length; c++) {
            if (chapters[c].say.length > 0) {
                chapter = c;
                sentence = 0;
                return true;
            }
        }
        return false;
    }

    /** 前のページ。話の最初のページなら前の話の最後のページ */
    boolean prevPage() {
        if (chapters.length == 0) return false;
        int start = pageStart(sentence);
        if (start > 0) {
            sentence = pageStart(start - 1);
            return true;
        }
        for (int c = chapter - 1; c >= 0; c--) {
            if (chapters[c].say.length > 0) {
                chapter = c;
                sentence = pageStart(chapters[c].say.length - 1);
                return true;
            }
        }
        sentence = 0;
        return true;
    }
}
