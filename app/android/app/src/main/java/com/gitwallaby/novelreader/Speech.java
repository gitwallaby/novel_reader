package com.gitwallaby.novelreader;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 部品: 文 → 音声ファイル。端末の読み上げ(TextToSpeech)は音声ファイルを作るだけに使う(speak は使わない) */
final class Speech {
    /** 会話の声の高さ(地の文は 1) */
    private static final float TALK_PITCH = 1.25f;

    static final class Job {
        final File file;
        /** 会話と地の文に分けて作るときの、つなぐ前のファイル。分けないときは空 */
        final List<File> pieces = new ArrayList<File>();
        final CountDownLatch done;
        volatile boolean bad = false;

        Job(File file, int count) {
            this.file = file;
            done = new CountDownLatch(count);
        }

        void delete() {
            file.delete();
            for (File f : pieces) f.delete();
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
        if (!ok) j.bad = true;
        j.done.countDown();
    }

    /**
     * 音声ファイル作りを頼む。同じ文をもう頼んでいればそれを返す。頼めなければ null。
     * parts=会話と地の文(声の高さを変えるときだけ。null なら1つの声)
     */
    Job make(String say, float rate, List<Talk.Part> parts) {
        synchronized (lock) {
            String name = name(say, parts);
            Job old = byText.get(name);
            if (old != null) return old;
            String id = "u" + (++jobSerial);
            Job j = new Job(new File(cacheDir(), id + ".wav"), parts == null ? 1 : parts.size());
            byText.put(name, j);
            tts.setSpeechRate(rate);
            boolean asked = true;
            if (parts == null) {
                asked = ask(id, j, say, j.file);
            } else {
                for (int i = 0; i < parts.size() && asked; i++) {
                    File f = parts.size() == 1 ? j.file : new File(cacheDir(), id + "_" + i + ".wav");
                    if (parts.size() > 1) j.pieces.add(f);
                    tts.setPitch(parts.get(i).talk ? TALK_PITCH : 1f);
                    asked = ask(id + "_" + i, j, parts.get(i).text, f);
                }
                tts.setPitch(1f);
            }
            if (asked) return j;
            byText.remove(name);
            return null;
        }
    }

    private boolean ask(String id, Job j, String say, File to) {
        jobs.put(id, j);
        String text = say.length() > 3900 ? say.substring(0, 3900) : say;
        if (tts.synthesizeToFile(text, new Bundle(), to, id) == TextToSpeech.SUCCESS) return true;
        jobs.remove(id);
        return false;
    }

    /** 同じ文でも、会話か地の文かで別の音声になる */
    private static String name(String say, List<Talk.Part> parts) {
        if (parts == null) return say;
        StringBuilder b = new StringBuilder();
        for (Talk.Part p : parts) b.append(p.talk ? '\u0001' : '\u0002').append(p.text);
        return b.toString();
    }

    /** できあがるのを待つ(長くても30秒) */
    boolean await(Job j, Wanted wanted) {
        try {
            for (int i = 0; i < 300 && wanted.still(); i++) {
                if (j.done.await(100, TimeUnit.MILLISECONDS)) return !j.bad && (j.pieces.isEmpty() || WavJoin.join(j.pieces, j.file));
            }
        } catch (InterruptedException e) {
            return false;
        }
        return false;
    }

    /** 鳴らし終わったファイルを消す */
    void forget(Job j) {
        synchronized (lock) {
            byText.values().remove(j);
            j.delete();
        }
    }

    /** 頼んである分を全部やめて、ファイルも消す */
    void drop() {
        synchronized (lock) {
            if (tts != null) tts.stop();
            for (Job j : byText.values()) {
                j.bad = true;
                while (j.done.getCount() > 0) j.done.countDown();
                j.delete();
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
