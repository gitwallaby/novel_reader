package com.gitwallaby.novelreader;

/**
 * 部品: 小説サイトの次の話・前の話を頼んで、届くのを待つ。
 * ページを開くのは Follower(SiteView の側)。ここは、待っている番号と向きだけを覚える。
 */
final class Episodes {
    private final Run run;
    private volatile Player.Follower follower;
    /** 次の話を開くのを待っている時の番号。待っていなければ -1 */
    private volatile int turning = -1;
    /** 読み上げを止めたまま頼んだ(届いても鳴らさない) */
    private volatile boolean quiet = false;
    /** 届いた話の、最後の文から始める(『前の文』で前の話へ戻ったとき) */
    private boolean fromLast = false;

    Episodes(Run run) {
        this.run = run;
    }

    void follower(Player.Follower f) {
        follower = f;
    }

    /** その作品の次の話を、サイトで開けるか */
    boolean can(Book book) {
        return follower != null && book != null && book.web();
    }

    boolean connected() {
        return follower != null;
    }

    boolean canGoBack() {
        return follower instanceof Player.Returner;
    }

    /** いまの番号で、もう頼んである */
    boolean pending() {
        return turning == run.gen;
    }

    /** 頼んだ話を、まだ待っているか */
    boolean waiting(int ticket) {
        return ticket == run.gen && ticket == turning && run.playing != quiet;
    }

    /** 話の終わりなら、次の話を頼む。頼んだ(待っている)なら true */
    boolean atEnd(int my, Book book) {
        if (!can(book)) return false;
        if (turning != my) ask(my, book.key, true, false);
        return true;
    }

    /** 次の話(next)か前の話を頼む。届いたら、読み上げ中なら続けて読み、止まっていれば置くだけ。last=届いた話の最後の文から */
    void ask(int my, String key, boolean next, boolean last) {
        turning = my;
        quiet = !run.playing;
        fromLast = last;
        if (next) follower.turn(my, key);
        else ((Player.Returner) follower).turnBack(my, key);
    }

    /** 読み上げていないときは、ページを進める(戻す)だけ */
    void step(String key, boolean next) {
        if (next) follower.step(key);
        else ((Player.Returner) follower).stepBack(key);
    }

    /** 頼んだ話が届いた。最後の文から始めるなら true */
    boolean arrived() {
        turning = -1;
        return fromLast;
    }

    void clear() {
        turning = -1;
    }
}
