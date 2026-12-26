package com.gitwallaby.novelreader;

import android.content.Context;
import java.io.File;

/** 部品: いま選ばれている読み方(速さ・会話の声・部品と声と高さ・次の話の音)。変えるのは持ち主(Player)の鍵の中だけ */
final class Style {
    private final Context ctx;

    float rate = 1.0f;
    /** 会話の声の高さを変える */
    boolean talk = false;
    String engine = "";
    String voice = "";
    float pitch = 1f;
    /** 次の話へ進むときの音(音量 0〜100) */
    boolean chime = false;
    int chimeVolume = 40;

    Style(Context ctx) {
        this.ctx = ctx;
    }

    /** 選ばれている部品・声・高さを、読み上げの側へ伝える */
    void apply(Speech speech) {
        speech.use(engine, voice, pitch);
    }

    boolean chiming() {
        return chime && chimeVolume > 0;
    }

    /** 次の話の音のファイル。作れなければ null */
    File chimeFile() {
        File f = new File(ctx.getCacheDir(), "chime.wav");
        return Chime.write(f, chimeVolume) ? f : null;
    }
}
