package com.gitwallaby.novelreader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/** 1文の中の会話と地の文の音声ファイルを、1つのファイルにつなぐ(鳴らす側は1つのファイルのまま) */
final class WavJoin {
    private WavJoin() {}

    /** 形が違ってつなげないときは false */
    static boolean join(List<File> from, File to) {
        try {
            ByteArrayOutputStream sound = new ByteArrayOutputStream();
            int rate = 0;
            int channels = 0;
            for (File f : from) {
                byte[] b = read(f);
                Wav w = Wav.parse(b);
                if (w == null || (rate != 0 && (w.rate != rate || w.channels != channels))) return false;
                rate = w.rate;
                channels = w.channels;
                sound.write(b, w.offset, w.length);
            }
            if (rate == 0) return false;
            int frame = 2 * channels;
            ByteBuffer head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            head.put(ascii("RIFF")).putInt(36 + sound.size()).put(ascii("WAVE"));
            head.put(ascii("fmt ")).putInt(16).putShort((short) 1).putShort((short) channels);
            head.putInt(rate).putInt(rate * frame).putShort((short) frame).putShort((short) 16);
            head.put(ascii("data")).putInt(sound.size());
            OutputStream out = new FileOutputStream(to);
            try {
                out.write(head.array());
                sound.writeTo(out);
            } finally {
                out.close();
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static byte[] ascii(String s) throws IOException {
        return s.getBytes("US-ASCII");
    }

    private static byte[] read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        } finally {
            in.close();
        }
    }
}
