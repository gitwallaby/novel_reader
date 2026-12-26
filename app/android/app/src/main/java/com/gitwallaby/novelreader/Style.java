package com.gitwallaby.novelreader;

import android.content.Context;
import java.io.File;

/** 部品: いま選ばれている読み方(速さ・会話の声・部品と声と高さ・読み始めと読み終わりの音)。変えるのは持ち主(Player)の鍵の中だけ */
final class Style {
    private final Context ctx;

    float rate = 1.0f;
    /** 会話の声の高さを変える */
    boolean talk = false;
    String engine = "";
    String voice = "";
    float pitch = 1f;
    /** 読み始めの音・読み終わりの音(音量 0〜100 は2つで同じ) */
    boolean chime = false;
    boolean chimeEnd = false;
    int chimeVolume = 40;

    Style(Context ctx) {
        this.ctx = ctx;
    }

    /** 選ばれている部品・声・高さを、読み上げの側へ伝える */
    void apply(Speech speech) {
        speech.use(engine, voice, pitch);
    }

    /** 読み始めの音を鳴らすか */
    boolean starting() {
        return chime && chimeVolume > 0;
    }

    /** 読み終わりの音を鳴らすか */
    boolean ending() {
        return chimeEnd && chimeVolume > 0;
    }

    /** 読み始めの音のファイル。作れなければ null */
    File startSound() {
        return sound("chime.wav", Chime.Kind.START);
    }

    /** 読み終わりの音のファイル。作れなければ null */
    File endSound() {
        return sound("chime_end.wav", Chime.Kind.END);
    }

    private File sound(String name, Chime.Kind kind) {
        File f = new File(ctx.getCacheDir(), name);
        return Chime.write(f, kind, chimeVolume) ? f : null;
    }
}
