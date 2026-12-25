package com.gitwallaby.novelreader;

import java.util.ArrayList;
import java.util.List;

/**
 * 1話の文の並びから、人の会話(「」『』の中)と地の文を分ける(Android に依存しない)。
 * 『K』のような言葉の強調は会話にしない。会話が何文も続くときは、閉じるまで会話のまま。
 */
final class Talk {
    static final class Part {
        final String text;
        final boolean talk;

        Part(String text, boolean talk) {
            this.text = text;
            this.talk = talk;
        }
    }

    /** 閉じ忘れとみなすまでの文の数 */
    private static final int LONGEST = 40;

    private final String[] say;
    /** その文が始まる時点の、開いたままのかっこの数 */
    private final int[] open;

    Talk(String[] say) {
        this.say = say;
        open = new int[say.length];
        int depth = 0;
        int since = 0;
        for (int i = 0; i < say.length; i++) {
            since = depth > 0 ? since + 1 : 0;
            if (depth > 0 && (since > LONGEST || starts(say[i], '「'))) {
                depth = 0;
                since = 0;
            }
            open[i] = depth;
            depth = scan(say[i], depth, null);
        }
    }

    /** 文を会話と地の文に分ける。全部が地の文なら null */
    List<Part> parts(int i) {
        List<Part> raw = new ArrayList<Part>();
        scan(say[i], open[i], raw);
        List<Part> out = new ArrayList<Part>();
        String head = "";
        for (Part p : raw) {
            Part last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (!speaks(p.text)) {
                // 記号だけの切れ端は隣に付ける
                if (last == null) head += p.text;
                else out.set(out.size() - 1, new Part(last.text + p.text, last.talk));
            } else if (last != null && last.talk == p.talk) {
                out.set(out.size() - 1, new Part(last.text + p.text, last.talk));
            } else {
                out.add(new Part(head + p.text, p.talk));
                head = "";
            }
        }
        for (Part p : out) {
            if (p.talk) return out;
        }
        return null;
    }

    private static int scan(String s, int depth, List<Part> out) {
        int from = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean opens = c == '「' || c == '『';
            boolean closes = c == '」' || c == '』';
            if (depth > 0) {
                if (opens) depth++;
                else if (closes && --depth == 0) {
                    if (out != null) out.add(new Part(s.substring(from, i + 1), true));
                    from = i + 1;
                }
            } else if (opens) {
                int end = close(s, i);
                if (end >= 0 && !spoken(s, i, end)) {
                    i = end;
                } else {
                    if (out != null && i > from) out.add(new Part(s.substring(from, i), false));
                    from = i;
                    depth = 1;
                }
            }
        }
        if (out != null && from < s.length()) out.add(new Part(s.substring(from), depth > 0));
        return depth;
    }

    /** i で開いたかっこが閉じる場所。この文の中で閉じなければ -1 */
    private static int close(String s, int i) {
        int depth = 0;
        for (int k = i; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c == '「' || c == '『') depth++;
            else if ((c == '」' || c == '』') && --depth == 0) return k;
        }
        return -1;
    }

    /** 同じ文の中で閉じるかっこが、人の言葉か */
    private static boolean spoken(String s, int i, int end) {
        String in = s.substring(i + 1, end);
        for (int k = 0; k < in.length(); k++) {
            if ("。！？!?…―".indexOf(in.charAt(k)) >= 0) return true;
        }
        boolean first = !speaks(s.substring(0, i));
        String after = s.substring(end + 1).trim();
        if (!speaks(after)) return first;
        boolean said = (after.startsWith("と") || after.startsWith("って"))
                && !after.startsWith("という") && !after.startsWith("といふ") && !after.startsWith("とか")
                && !after.startsWith("とは") && !after.startsWith("との") && !after.startsWith("とも");
        return said && (first || in.length() >= 5);
    }

    private static boolean starts(String s, char c) {
        String t = s.replaceAll("^[\\s　]+", "");
        return t.length() > 0 && t.charAt(0) == c;
    }

    private static boolean speaks(String s) {
        for (int i = 0; i < s.length(); i += Character.charCount(s.codePointAt(i))) {
            if (Character.isLetterOrDigit(s.codePointAt(i))) return true;
        }
        return false;
    }
}
