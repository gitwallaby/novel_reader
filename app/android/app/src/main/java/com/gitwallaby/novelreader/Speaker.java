package com.gitwallaby.novelreader;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioRouting;
import android.media.AudioTrack;
import android.os.Handler;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/** 部品: 音声ファイルを鳴らす。出力先を確かめてから鳴らし、鳴らしてよい所でなくなったら止める */
final class Speaker {
    /** 鳴らしている側からの問い合わせ先 */
    interface Session {
        /** まだ鳴らし続けるか */
        boolean alive();

        /** 鳴らしてはいけない所へ切り替わった */
        void routeLost();
    }

    private final Routes routes;
    private final Handler main;
    private volatile AudioTrack track;
    private volatile int targetId = -1;

    Speaker(Routes routes, Handler main) {
        this.routes = routes;
        this.main = main;
    }

    /** いま(最後に)鳴らしている出力先の番号 */
    int targetId() {
        return targetId;
    }

    /** いま出ている音を、溜まっている分も捨ててすぐ止める */
    void hush() {
        AudioTrack t = track;
        if (t == null) return;
        try {
            t.setVolume(0f);
            t.pause();
            t.flush();
        } catch (Exception e) {
            // すでに片づいている
        }
    }

    /**
     * 1つの音声ファイルを鳴らす。出力先が鳴らしてよいものだと確かめられるまで、無音だけを流す。
     * 戻り値: null=最後まで鳴らした(または途中で操作された) / 止める理由
     */
    String play(File f, final Session s) {
        AudioTrack t = null;
        try {
            byte[] b = read(f);
            Wav w = Wav.parse(b);
            if (w == null) return "tts";
            AudioDeviceInfo target = routes.pick();
            if (target == null) return "no_output";
            int frame = 2 * w.channels;
            int mask = w.channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
            int min = AudioTrack.getMinBufferSize(w.rate, mask, AudioFormat.ENCODING_PCM_16BIT);
            t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(w.rate)
                            .setChannelMask(mask)
                            .build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(Math.max(min, w.rate / 5 * frame))
                    .build();
            targetId = target.getId();
            track = t;
            t.setPreferredDevice(target);
            t.addOnRoutingChangedListener(new AudioRouting.OnRoutingChangedListener() {
                @Override
                public void onRoutingChanged(AudioRouting router) {
                    AudioDeviceInfo d = router.getRoutedDevice();
                    if (d != null && !routes.allowed(d) && s.alive()) s.routeLost();
                }
            }, main);
            if (!s.alive()) return null;
            t.play();
            int chunk = w.rate / 50 * frame;
            byte[] silence = new byte[chunk];
            long written = 0;
            boolean ok = false;
            for (int i = 0; i < 60; i++) {
                if (!s.alive()) return null;
                int n = t.write(silence, 0, chunk);
                if (n < 0) return "tts";
                written += n / frame;
                AudioDeviceInfo d = t.getRoutedDevice();
                if (d != null && i >= 8) {
                    if (!routes.allowed(d)) return "route";
                    ok = true;
                    break;
                }
            }
            if (!ok) return "route";
            int off = w.offset;
            int end = w.offset + w.length;
            while (off < end) {
                if (!s.alive()) return null;
                if (!routes.allowed(t.getRoutedDevice())) return "route";
                int n = t.write(b, off, Math.min(chunk, end - off));
                if (n < 0) return "tts";
                if (n == 0) Thread.sleep(10);
                off += n;
                written += n / frame;
            }
            // stop() は再生位置が 0 に戻ることがあるので使わない。後ろに無音を足して最後まで押し出し、
            // 声の終わりの位置まで進むのを待つ
            long end2 = written;
            int tail = Math.max(t.getBufferSizeInFrames(), w.rate / 5);
            for (int sent = 0; sent < tail && s.alive(); ) {
                if (!routes.allowed(t.getRoutedDevice())) return "route";
                int n = t.write(silence, 0, chunk);
                if (n < 0) return "tts";
                if (n == 0) Thread.sleep(10);
                sent += n / frame;
            }
            long limit = System.currentTimeMillis() + 2000;
            while (s.alive() && t.getPlaybackHeadPosition() < end2 && System.currentTimeMillis() < limit) {
                AudioDeviceInfo d = t.getRoutedDevice();
                if (d != null && !routes.allowed(d)) return "route";
                Thread.sleep(20);
            }
            return null;
        } catch (Exception e) {
            return s.alive() ? "tts" : null;
        } finally {
            if (t != null) {
                if (track == t) track = null;
                try {
                    t.setVolume(0f);
                    t.pause();
                    t.flush();
                } catch (Exception e) {
                    // 片づけ中
                }
                t.release();
            }
        }
    }

    private static byte[] read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) {
                int k = in.read(b, n, b.length - n);
                if (k < 0) break;
                n += k;
            }
            return b;
        } finally {
            in.close();
        }
    }
}
