package com.gitwallaby.novelreader;

/**
 * 部品: 通知・ロック画面の再生の枠・Bluetooth や車の画面へ渡す文。
 * 作品名と話の名前は、『作品名を表示』がオンの間だけ。それ以外は、どの作品か分からない文。本文は入れない。
 */
final class Caption {
    final String title;
    final String text;

    private Caption(String title, String text) {
        this.title = title;
        this.text = text;
    }

    /** いつ誰に見られてもよい文。ロック画面で中身を隠すときにも使う */
    static Caption plain(boolean playing) {
        return new Caption(playing ? "読み上げ中" : "一時停止", "");
    }

    static Caption of(boolean playing, boolean named, Book b) {
        return named && b != null ? new Caption(b.title, b.chapterTitle()) : plain(playing);
    }
}
