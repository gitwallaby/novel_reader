package com.gitwallaby.novelreader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 部品: 次の話へ進むときの短い音を、音声ファイルとして作る(Android に依存しない)。
 * 鳴らすのは読み上げと同じ Speaker なので、出力先の決まりがそのまま当たる。音量はファイルの中身で決める。
 */
final class Chime {
    static final int RATE = 22050;
    private static final double[] NOTES = { 880.0, 1174.7 };
    private static final double SECONDS = 0.16;

    private Chime() {}

    /** volume=0〜100。作れなければ false */
    static boolean write(File to, int volume) {
        int each = (int) (RATE * SECONDS);
        int size = each * NOTES.length * 2;
        ByteBuffer b = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[] { 'R', 'I', 'F', 'F' }).putInt(36 + size).put(new byte[] { 'W', 'A', 'V', 'E' });
        b.put(new byte[] { 'f', 'm', 't', ' ' }).putInt(16).putShort((short) 1).putShort((short) 1);
        b.putInt(RATE).putInt(RATE * 2).putShort((short) 2).putShort((short) 16);
        b.put(new byte[] { 'd', 'a', 't', 'a' }).putInt(size);
        double peak = Math.max(0, Math.min(100, volume)) / 100.0 * 12000;
        for (double hz : NOTES) {
            for (int i = 0; i < each; i++) {
                double fade = Math.min(1.0, Math.min(i, each - 1 - i) / (RATE * 0.012));
                b.putShort((short) Math.round(Math.sin(2 * Math.PI * hz * i / RATE) * peak * fade));
            }
        }
        try {
            OutputStream out = new FileOutputStream(to);
            try {
                out.write(b.array());
            } finally {
                out.close();
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
