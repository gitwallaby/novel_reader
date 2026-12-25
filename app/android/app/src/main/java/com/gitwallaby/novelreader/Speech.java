package com.gitwallaby.novelreader;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 部品: 文 → 音声ファイル。端末の読み上げ(TextToSpeech)は音声ファイルを作るだけに使う(speak は使わない) */
final class Speech {
    static final class Job {
        final File file;
        final CountDownLatch done = new CountDownLatch(1);
        volatile boolean ok = false;

        Job(File file) {
            this.file = file;
        }
    }

    private final Context ctx;
    /** 持ち主(Player)と同じ鍵を使う */
    private final Object lock;
    private TextToSpeech tts;
    private final CountDownLatch ttsInit = new CountDownLatch(1);
    private volatile boolean ttsOk = false;
    private final Map<String, Job> jobs = new ConcurrentHashMap<String, Job>();
    private final Map<String, Job> byText = new HashMap<String, Job>();
    private int jobSerial = 0;

    Speech(Context ctx, Object lock) {
        this.ctx = ctx;
        this.lock = lock;
        clearCache();
    }

    /** 日本語の読み上げが使えるようになるまで待つ(長くても10秒。wanted でなくなったら待たない) */
    boolean ready(Wanted wanted) {
        synchronized (lock) {
            if (tts == null) {
                tts = new TextToSpeech(ctx, new TextToSpeech.OnInitListener() {
                    @Override
                    public void onInit(int status) {
                        if (status == TextToSpeech.SUCCESS) {
                            try {
                                ttsOk = tts.setLanguage(Locale.JAPAN) >= TextToSpeech.LANG_AVAILABLE;
                            } catch (Exception e) {
                                ttsOk = false;
                            }
                            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                                @Override
                                public void onStart(String id) {}

                                @Override
                                public void onDone(String id) {
                                    finish(id, true);
                                }

                                @Override
                                @SuppressWarnings("deprecation")
                                public void onError(String id) {
                                    finish(id, false);
                                }
                            });
                        }
                        ttsInit.countDown();
                    }
                });
            }
        }
        try {
            for (int i = 0; i < 100 && wanted.still(); i++) {
                if (ttsInit.await(100, TimeUnit.MILLISECONDS)) break;
            }
        } catch (InterruptedException e) {
            return false;
        }
        return ttsOk;
    }

    private void finish(String id, boolean ok) {
        Job j = jobs.remove(id);
        if (j == null) return;
        j.ok = ok;
        j.done.countDown();
    }

    /** 音声ファイル作りを頼む。同じ文をもう頼んでいればそれを返す。頼めなければ null */
    Job make(String say, float rate) {
        synchronized (lock) {
            Job old = byText.get(say);
            if (old != null) return old;
            String id = "u" + (++jobSerial);
            Job j = new Job(new File(cacheDir(), id + ".wav"));
            jobs.put(id, j);
            byText.put(say, j);
            String text = say.length() > 3900 ? say.substring(0, 3900) : say;
            tts.setSpeechRate(rate);
            if (tts.synthesizeToFile(text, new Bundle(), j.file, id) != TextToSpeech.SUCCESS) {
                jobs.remove(id);
                byText.remove(say);
                return null;
            }
            return j;
        }
    }

    /** できあがるのを待つ(長くても30秒) */
    boolean await(Job j, Wanted wanted) {
        try {
            for (int i = 0; i < 300 && wanted.still(); i++) {
                if (j.done.await(100, TimeUnit.MILLISECONDS)) return j.ok;
            }
        } catch (InterruptedException e) {
            return false;
        }
        return false;
    }

    /** 鳴らし終わったファイルを消す */
    void forget(String say, Job j) {
        synchronized (lock) {
            if (byText.get(say) == j) byText.remove(say);
            j.file.delete();
        }
    }

    /** 頼んである分を全部やめて、ファイルも消す */
    void drop() {
        synchronized (lock) {
            if (tts != null) tts.stop();
            for (Job j : byText.values()) {
                j.done.countDown();
                j.file.delete();
            }
            byText.clear();
            jobs.clear();
        }
    }

    private File cacheDir() {
        File d = new File(ctx.getCacheDir(), "speech");
        d.mkdirs();
        return d;
    }

    private void clearCache() {
        File[] fs = cacheDir().listFiles();
        if (fs == null) return;
        for (File f : fs) f.delete();
    }
}
