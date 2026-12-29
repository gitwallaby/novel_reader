package com.gitwallaby.novelreader;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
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
    private CountDownLatch ttsInit = new CountDownLatch(1);
    private volatile boolean ttsOk = false;
    /** 選ばれている読み上げの部品・声・高さ(空・1 は端末の標準) */
    private String engine = "";
    private String voice = "";
    private float pitch = 1f;
    /** いま読み上げの部品に伝えてある声と高さ */
    private String voiceNow = "";
    /** 選んだ声に切り替えられなかった回数。文ごとにやり直すのは、この回数まで */
    private int missed = 0;
    private static final int TRIES = 20;
    /** 声を選ばないときに使われる声の名前 */
    private String standard = "";
    private float pitchNow = 1f;
    private final Map<String, Job> jobs = new ConcurrentHashMap<String, Job>();
    private final Map<String, Job> byText = new HashMap<String, Job>();
    private int jobSerial = 0;

    Speech(Context ctx, Object lock) {
        this.ctx = ctx;
        this.lock = lock;
        clearCache();
    }

    /** 読み上げの部品・声・高さを選ぶ。部品を変えたときは作り直す */
    void use(String newEngine, String newVoice, float newPitch) {
        synchronized (lock) {
            boolean other = !newEngine.equals(engine);
            missed = 0;
            engine = newEngine;
            voice = newVoice;
            pitch = newPitch;
            if (other) close();
            else if (tts != null && ttsOk) tune();
        }
    }

    private void close() {
        if (tts == null) return;
        drop();
        try {
            tts.shutdown();
        } catch (Exception e) {
            // すでに閉じている
        }
        tts = null;
        ttsOk = false;
        ttsInit = new CountDownLatch(1);
        voiceNow = "";
        standard = "";
        pitchNow = 1f;
    }

    /** 選ばれている声と高さを伝える(変わった分だけ)。声は、本当に切り替わったときだけ『伝えた』とする */
    private void tune() {
        if (!voice.equals(voiceNow)) {
            if (change()) voiceNow = voice;
            else missed++;
        }
        if (pitch != pitchNow) {
            tts.setPitch(pitch);
            pitchNow = pitch;
        }
    }

    /** 選ばれている声に切り替える。部品がまだ声の一覧を出せないことがあるので、できなければ false */
    private boolean change() {
        try {
            if (voice.length() == 0) return tts.setLanguage(Locale.JAPAN) >= TextToSpeech.LANG_AVAILABLE;
            for (Voice v : tts.getVoices()) {
                if (voice.equals(v.getName())) return tts.setVoice(v) == TextToSpeech.SUCCESS;
            }
        } catch (Exception e) {
            // その声を使えない部品では、いまの声のまま
        }
        return false;
    }

    private void create() {
        final CountDownLatch latch = ttsInit;
        TextToSpeech.OnInitListener l = new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                synchronized (lock) {
                    // 作り直す前の部品からの知らせは捨てる
                    if (latch != ttsInit) {
                        latch.countDown();
                        return;
                    }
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
                        if (ttsOk) {
                            try {
                                standard = tts.getVoice().getName();
                            } catch (Exception e) {
                                standard = "";
                            }
                            tune();
                        }
                    }
                    latch.countDown();
                }
            }
        };
        tts = engine.length() == 0 ? new TextToSpeech(ctx, l) : new TextToSpeech(ctx, l, engine);
    }

    /** 日本語の読み上げが使えるようになるまで待つ(長くても10秒。wanted でなくなったら待たない) */
    boolean ready(Wanted wanted) {
        CountDownLatch latch;
        synchronized (lock) {
            if (tts == null) create();
            latch = ttsInit;
        }
        try {
            for (int i = 0; i < 100 && wanted.still(); i++) {
                if (latch.await(100, TimeUnit.MILLISECONDS)) break;
            }
        } catch (InterruptedException e) {
            return false;
        }
        return ttsOk;
    }

    /** 端末に入っている読み上げの部品。{番号, 名前} */
    List<String[]> engines() {
        List<String[]> out = new ArrayList<String[]>();
        synchronized (lock) {
            if (tts == null) return out;
            try {
                for (TextToSpeech.EngineInfo e : tts.getEngines()) out.add(new String[] { e.name, e.label });
            } catch (Exception e) {
                // 一覧を出せない部品では空
            }
        }
        return out;
    }

    /** 日本語の声。端末の中だけで読めるものに限る(ネットに文章を送る声は出さない) */
    List<String> voices() {
        List<String> out = new ArrayList<String>();
        synchronized (lock) {
            if (tts == null || !ttsOk) return out;
            try {
                for (Voice v : tts.getVoices()) {
                    String lang = v.getLocale().getLanguage();
                    if (!"ja".equals(lang) && !"jpn".equals(lang)) continue;
                    if (v.isNetworkConnectionRequired()) continue;
                    if (v.getFeatures() != null && v.getFeatures().contains("notInstalled")) continue;
                    out.add(v.getName());
                }
            } catch (Exception e) {
                // 一覧を出せない部品では空
            }
        }
        Collections.sort(out);
        return out;
    }

    /** 声を選ばないときに使われる声の名前。分からなければ空 */
    String standard() {
        synchronized (lock) {
            return standard;
        }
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
            if (!voice.equals(voiceNow) && missed < TRIES) tune();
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
                    tts.setPitch(parts.get(i).talk ? pitch * TALK_PITCH : pitch);
                    asked = ask(id + "_" + i, j, parts.get(i).text, f);
                }
                tts.setPitch(pitch);
                pitchNow = pitch;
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
