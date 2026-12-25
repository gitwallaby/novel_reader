package com.gitwallaby.novelreader;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRouting;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 読み上げの本体。端末の読み上げ(TextToSpeech)は『音声ファイルを作る』だけに使い(speak は使わない)、
 * 音は自分の AudioTrack から出す。こうすると出力先を指定でき、いまの出力先を確かめてから鳴らせる。
 * 画面(WebView)が止まっていても、ここだけで次の文・次の話へ進む。
 */
final class Player {
    interface Listener {
        void onState();

        void onOutputs();
    }

    /** 小説サイトの次の話を開く役(SiteView) */
    interface Follower {
        void turn(int ticket, String key);

        void step(String key);
    }

    static final class Out {
        String key;
        String name;
        String kind;
        boolean connected;
        boolean allowed;
    }

    private static Player inst;

    static synchronized Player get(Context c) {
        if (inst == null) inst = new Player(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;
    private final AudioManager am;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<Listener>();
    private final PowerManager.WakeLock wake;

    private Book book;
    private volatile boolean playing = false;
    private volatile int gen = 0;
    /** 次の話を開くのを待っている時の gen。待っていなければ -1 */
    private volatile int turning = -1;
    private volatile Follower follower;
    private volatile String reason = "";
    private float rate = 1.0f;
    boolean hidden = false;

    private volatile AudioTrack track;
    private volatile int targetId = -1;

    private TextToSpeech tts;
    private final CountDownLatch ttsInit = new CountDownLatch(1);
    private volatile boolean ttsOk = false;

    private static final class Job {
        final File file;
        final CountDownLatch done = new CountDownLatch(1);
        volatile boolean ok = false;

        Job(File file) {
            this.file = file;
        }
    }

    private final Map<String, Job> jobs = new ConcurrentHashMap<String, Job>();
    private final Map<String, Job> byText = new HashMap<String, Job>();
    private int jobSerial = 0;
    private AudioFocusRequest focus;

    private Player(Context c) {
        ctx = c;
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        prefs = c.getSharedPreferences("nv", Context.MODE_PRIVATE);
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "novelreader:play");
        wake.setReferenceCounted(false);
        clearCache();
        // イヤホンが抜けた・Bluetooth が切れた時の知らせ。鳴り出す前に止める
        c.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                stop("route");
            }
        }, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        am.registerAudioDeviceCallback(new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                remember();
                tellOutputs();
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                for (AudioDeviceInfo d : removed) {
                    if (d.getId() == targetId) stop("route");
                }
                tellOutputs();
            }
        }, main);
        remember();
    }

    synchronized void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    synchronized void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void tell(final boolean outputs) {
        main.post(new Runnable() {
            @Override
            public void run() {
                List<Listener> copy;
                synchronized (Player.this) {
                    copy = new ArrayList<Listener>(listeners);
                }
                for (Listener l : copy) {
                    if (outputs) l.onOutputs();
                    else l.onState();
                }
            }
        });
    }

    private void tellState() {
        tell(false);
    }

    private void tellOutputs() {
        tell(true);
    }

    // ---- 作品と現在地 ----

    synchronized Book book() {
        return book;
    }

    boolean playing() {
        return playing;
    }

    String reason() {
        return reason;
    }

    synchronized void setFollower(Follower f) {
        follower = f;
    }

    /** 次の話を開くのを、まだ待っているか */
    boolean waiting(int ticket) {
        return playing && ticket == gen && ticket == turning;
    }

    /** 小説サイトの話の終わりなら、次の話を頼む。頼んだ(待っている)なら true */
    private synchronized boolean turnPage(int my) {
        if (follower == null || book == null || !book.web()) return false;
        if (turning != my) {
            turning = my;
            follower.turn(my, book.key);
        }
        return true;
    }

    /** 次の話が取れた。最初から読み続ける */
    synchronized void follow(int ticket, Book b) {
        if (!waiting(ticket)) return;
        b.pageSize = book.pageSize;
        book = b;
        turning = -1;
        save();
        wake.acquire(4 * 60 * 60 * 1000L);
        restart();
        tellState();
    }

    void followFailed(int ticket, String why) {
        synchronized (this) {
            if (!waiting(ticket)) return;
        }
        stop(why);
    }

    synchronized void load(Book b, int pageSize, float newRate) {
        stop("");
        book = b;
        book.pageSize = pageSize;
        rate = newRate;
        String saved = prefs.getString("pos:" + b.key, "");
        int i = saved.indexOf(',');
        if (i > 0) {
            try {
                book.moveTo(Integer.parseInt(saved.substring(0, i)), Integer.parseInt(saved.substring(i + 1)));
            } catch (NumberFormatException e) {
                book.moveTo(0, 0);
            }
        }
        // 小説サイトの話を読み終えたまま開き直したときは、最初から
        if (book.web() && book.sentence >= book.sentenceCount() - 1) book.moveTo(0, 0);
        tellState();
    }

    synchronized void options(int pageSize, float newRate, boolean hide) {
        hidden = hide;
        if (book != null) book.pageSize = pageSize;
        if (newRate != rate) {
            rate = newRate;
            // 次の話を待っている間は、そのまま(開いた話から新しい速さになる)
            if (playing && turning != gen) restart();
        }
        tellState();
    }

    private void save() {
        if (book != null) prefs.edit().putString("pos:" + book.key, book.chapter + "," + book.sentence).apply();
    }

    synchronized void nextPage() {
        if (book == null) return;
        if (book.nextPage()) {
            moved();
        } else if (playing) {
            // いまの音を止めて、次の話へ(すでに待っていれば何もしない)
            if (turning != gen && follower != null && book.web()) {
                ++gen;
                hush();
                dropJobs();
                turnPage(gen);
            }
        } else if (follower != null && book.web()) {
            follower.step(book.key);
        }
    }

    synchronized void prevPage() {
        if (book != null && book.prevPage()) moved();
    }

    synchronized void jump(int c, int s) {
        if (book == null) return;
        book.moveTo(c, s);
        moved();
    }

    private void moved() {
        save();
        if (playing) restart();
        tellState();
    }

    // ---- 再生と停止 ----

    synchronized void play() {
        if (book == null || playing) return;
        remember();
        if (pickTarget() == null) {
            reason = "no_output";
            tellState();
            return;
        }
        if (!takeFocus()) {
            reason = "focus";
            tellState();
            return;
        }
        playing = true;
        reason = "";
        try {
            PlayerService.start(ctx);
        } catch (Exception e) {
            // 通知が出せなくても再生は続ける
        }
        wake.acquire(4 * 60 * 60 * 1000L);
        restart();
        tellState();
    }

    synchronized void pause() {
        stop("");
    }

    /** 止める。why は画面に出す理由(""=自分で止めた) */
    void stop(String why) {
        hush();
        synchronized (this) {
            boolean was = playing;
            playing = false;
            gen++;
            turning = -1;
            hush();
            dropJobs();
            if (wake.isHeld()) wake.release();
            if (was) {
                reason = why;
                dropFocus();
                tellState();
            }
        }
    }

    /** いま出ている音を、溜まっている分も捨ててすぐ止める */
    private void hush() {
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

    private synchronized void restart() {
        final int my = ++gen;
        hush();
        dropJobs();
        new Thread(new Runnable() {
            @Override
            public void run() {
                loop(my);
            }
        }, "nv-play").start();
    }

    private boolean alive(int my) {
        return playing && my == gen;
    }

    private void loop(int my) {
        if (!readyTts(my)) {
            if (alive(my)) stop("tts");
            return;
        }
        while (alive(my)) {
            String say;
            String next = null;
            float r;
            synchronized (this) {
                if (!alive(my)) return;
                say = book.current();
                int[] n = book.following(book.chapter, book.sentence);
                if (n != null) next = book.sayAt(n[0], n[1]);
                r = rate;
            }
            if (say.length() > 0) {
                Job job = synth(say, r, my);
                if (next != null && next.length() > 0) synth(next, r, my);
                if (job == null || !await(job, my)) {
                    if (alive(my)) stop("tts");
                    return;
                }
                String bad = playFile(job.file, my);
                forget(say, job);
                if (bad != null) {
                    if (alive(my)) stop(bad);
                    return;
                }
            }
            synchronized (this) {
                if (!alive(my)) return;
                if (!book.advance()) {
                    if (turnPage(my)) return;
                    break;
                }
                save();
                tellState();
            }
        }
        if (alive(my)) stop("end");
    }

    // ---- 音声ファイルを作る ----

    private boolean readyTts(int my) {
        synchronized (this) {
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
            for (int i = 0; i < 100 && alive(my); i++) {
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

    private synchronized Job synth(String say, float r, int my) {
        if (!alive(my)) return null;
        Job old = byText.get(say);
        if (old != null) return old;
        String id = "u" + (++jobSerial);
        Job j = new Job(new File(cacheDir(), id + ".wav"));
        jobs.put(id, j);
        byText.put(say, j);
        String text = say.length() > 3900 ? say.substring(0, 3900) : say;
        tts.setSpeechRate(r);
        if (tts.synthesizeToFile(text, new Bundle(), j.file, id) != TextToSpeech.SUCCESS) {
            jobs.remove(id);
            byText.remove(say);
            return null;
        }
        return j;
    }

    private boolean await(Job j, int my) {
        try {
            for (int i = 0; i < 300 && alive(my); i++) {
                if (j.done.await(100, TimeUnit.MILLISECONDS)) return j.ok;
            }
        } catch (InterruptedException e) {
            return false;
        }
        return false;
    }

    private synchronized void forget(String say, Job j) {
        if (byText.get(say) == j) byText.remove(say);
        j.file.delete();
    }

    private synchronized void dropJobs() {
        if (tts != null) tts.stop();
        for (Job j : byText.values()) {
            j.done.countDown();
            j.file.delete();
        }
        byText.clear();
        jobs.clear();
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

    // ---- 出力先 ----

    private boolean allowed(AudioDeviceInfo d) {
        if (d == null) return false;
        String kind = Outputs.kind(d.getType());
        if (kind == null) return false;
        String key = Outputs.key(kind, String.valueOf(d.getProductName()));
        return prefs.getBoolean("allow:" + key, Outputs.defaultAllowed(kind));
    }

    /** いまつながっていて、鳴らしてよい出力先(有線→USB→Bluetooth の順)。無ければ null */
    private AudioDeviceInfo pickTarget() {
        AudioDeviceInfo[] all = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        for (String want : new String[] { Outputs.WIRED, Outputs.USB, Outputs.BLUETOOTH }) {
            for (AudioDeviceInfo d : all) {
                if (want.equals(Outputs.kind(d.getType())) && allowed(d)) return d;
            }
        }
        return null;
    }

    /** 一度つながった出力先を覚える(外していても設定できるように) */
    private synchronized void remember() {
        SharedPreferences.Editor e = prefs.edit();
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            String kind = Outputs.kind(d.getType());
            if (kind == null) continue;
            String name = String.valueOf(d.getProductName()).trim();
            e.putString("known:" + Outputs.key(kind, name), kind + "\n" + name);
        }
        e.apply();
    }

    synchronized List<Out> outputs() {
        remember();
        Map<String, Out> m = new LinkedHashMap<String, Out>();
        for (Map.Entry<String, ?> en : prefs.getAll().entrySet()) {
            if (!en.getKey().startsWith("known:")) continue;
            String[] v = String.valueOf(en.getValue()).split("\n", 2);
            Out o = new Out();
            o.key = en.getKey().substring(6);
            o.kind = v[0];
            o.name = Outputs.WIRED.equals(v[0]) || v.length < 2 ? "" : v[1];
            o.allowed = prefs.getBoolean("allow:" + o.key, Outputs.defaultAllowed(o.kind));
            m.put(o.key, o);
        }
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            String kind = Outputs.kind(d.getType());
            if (kind == null) continue;
            Out o = m.get(Outputs.key(kind, String.valueOf(d.getProductName())));
            if (o != null) o.connected = true;
        }
        return new ArrayList<Out>(m.values());
    }

    void setAllowed(String key, boolean on) {
        prefs.edit().putBoolean("allow:" + key, on).apply();
        // 鳴っている最中に『鳴らさない』へ変えたら、次の確かめを待たずに止める
        if (playing && !on) stop("route");
        tellOutputs();
    }

    /**
     * 1つの音声ファイルを鳴らす。出力先が鳴らしてよいものだと確かめられるまで、無音だけを流す。
     * 戻り値: null=最後まで鳴らした(または途中で操作された) / 止める理由
     */
    private String playFile(File f, int my) {
        AudioTrack t = null;
        try {
            byte[] b = read(f);
            Wav w = Wav.parse(b);
            if (w == null) return "tts";
            AudioDeviceInfo target = pickTarget();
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
                    if (d != null && !allowed(d) && alive(my)) stop("route");
                }
            }, main);
            if (!alive(my)) return null;
            t.play();
            int chunk = w.rate / 50 * frame;
            byte[] silence = new byte[chunk];
            long written = 0;
            boolean ok = false;
            for (int i = 0; i < 60; i++) {
                if (!alive(my)) return null;
                int n = t.write(silence, 0, chunk);
                if (n < 0) return "tts";
                written += n / frame;
                AudioDeviceInfo d = t.getRoutedDevice();
                if (d != null && i >= 8) {
                    if (!allowed(d)) return "route";
                    ok = true;
                    break;
                }
            }
            if (!ok) return "route";
            int off = w.offset;
            int end = w.offset + w.length;
            while (off < end) {
                if (!alive(my)) return null;
                if (!allowed(t.getRoutedDevice())) return "route";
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
            for (int sent = 0; sent < tail && alive(my); ) {
                if (!allowed(t.getRoutedDevice())) return "route";
                int n = t.write(silence, 0, chunk);
                if (n < 0) return "tts";
                if (n == 0) Thread.sleep(10);
                sent += n / frame;
            }
            long limit = System.currentTimeMillis() + 2000;
            while (alive(my) && t.getPlaybackHeadPosition() < end2 && System.currentTimeMillis() < limit) {
                AudioDeviceInfo d = t.getRoutedDevice();
                if (d != null && !allowed(d)) return "route";
                Thread.sleep(20);
            }
            return null;
        } catch (Exception e) {
            return alive(my) ? "tts" : null;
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

    // ---- 他の音との関係(電話などが来たら止める) ----

    private boolean takeFocus() {
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(new AudioManager.OnAudioFocusChangeListener() {
                    @Override
                    public void onAudioFocusChange(int change) {
                        if (change < 0) stop("");
                    }
                })
                .build();
        return am.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void dropFocus() {
        if (focus != null) am.abandonAudioFocusRequest(focus);
        focus = null;
    }
}
