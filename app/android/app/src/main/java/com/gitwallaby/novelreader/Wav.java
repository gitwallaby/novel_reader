package com.gitwallaby.novelreader;

/** 読み上げが作った WAV ファイルの中身の場所を調べる(16ビットの PCM だけ) */
final class Wav {
    final int rate;
    final int channels;
    final int offset;
    final int length;

    private Wav(int rate, int channels, int offset, int length) {
        this.rate = rate;
        this.channels = channels;
        this.offset = offset;
        this.length = length;
    }

    private static int u16(byte[] b, int i) {
        return (b[i] & 0xff) | ((b[i + 1] & 0xff) << 8);
    }

    private static int u32(byte[] b, int i) {
        return u16(b, i) | (u16(b, i + 2) << 16);
    }

    private static boolean tag(byte[] b, int i, String t) {
        for (int k = 0; k < 4; k++) {
            if (b[i + k] != (byte) t.charAt(k)) return false;
        }
        return true;
    }

    /** 読めない形なら null */
    static Wav parse(byte[] b) {
        if (b == null || b.length < 44 || !tag(b, 0, "RIFF") || !tag(b, 8, "WAVE")) return null;
        int rate = 0;
        int ch = 0;
        int i = 12;
        while (i + 8 <= b.length) {
            int size = u32(b, i + 4);
            int body = i + 8;
            if (tag(b, i, "fmt ") && body + 16 <= b.length) {
                if (u16(b, body) != 1 || u16(b, body + 14) != 16) return null;
                ch = u16(b, body + 2);
                rate = u32(b, body + 4);
            } else if (tag(b, i, "data")) {
                if (rate <= 0 || (ch != 1 && ch != 2)) return null;
                int len = (size <= 0 || size > b.length - body) ? b.length - body : size;
                len -= len % (2 * ch);
                return new Wav(rate, ch, body, len);
            }
            if (size < 0 || size > b.length) return null;
            i = body + size + (size & 1);
        }
        return null;
    }
}
