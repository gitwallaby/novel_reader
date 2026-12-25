package com.gitwallaby.novelreader;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;

/**
 * 読み上げの進行役。現在地と再生・停止を持ち、部品をつなぐ:
 * Speech(文→音声ファイル) / Speaker(自分の AudioTrack で鳴らす) / Routes(出力先) / Focus(他の音) / Notebook(続きの場所・本棚・履歴・しおり) / Sleep(眠るまで)。
 * 端末の読み上げは音声ファイル作りだけに使うので、出力先を指定でき、確かめてから鳴らせる。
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

    /** 前の話へも戻れる役(SiteTurner) */
    interface Returner {
        void turnBack(int ticket, String key);

        void stepBack(String key);
    }

    private static Player inst;

    static synchronized Player get(Context c) {
        if (inst == null) inst = new Player(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;
    private final Speech speech;
    private final Speaker speaker;
    private final Routes routes;
    private final Focus focus;
    private final Notebook notebook;
    private final Words words;
    private final Sleep sleep = new Sleep();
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
    /** 会話の声の高さを変える */
    private boolean talk = false;
    boolean hidden = false;
    /** 通知に作品名と話の名前を出す(初めは出さない) */
    boolean titles = false;
    private String engine = "";
    private String voice = "";
    private float pitch = 1f;
    /** 次の話へ進むときの音(音量 0〜100) */
    private boolean chime = false;
    private int chimeVolume = 40;
    /** 次に読む前に、音を1回鳴らす */
    private boolean announce = false;
    private boolean previewing = false;

    private Player(Context c) {
        ctx = c;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        SharedPreferences prefs = c.getSharedPreferences("nv", Context.MODE_PRIVATE);
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "novelreader:play");
        wake.setReferenceCounted(false);
        routes = new Routes(am, prefs, this);
        speech = new Speech(ctx, this);
        speaker = new Speaker(routes, main);
        notebook = new Notebook(prefs);
        words = new Words(prefs);
        focus = new Focus(am, new Runnable() {
            @Override
            public void run() {
                stop("");
            }
        });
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
                routes.remember();
                tellOutputs();
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                for (AudioDeviceInfo d : removed) {
                    if (d.getId() == speaker.targetId()) stop("route");
                }
                tellOutputs();
            }
        }, main);
        routes.remember();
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

    /** 開こうとしているのが次の話か(前の話のときは、音を鳴らさない) */
    private boolean forward = true;

    /** 次の話を開くのを、まだ待っているか */
    boolean waiting(int ticket) {
        return playing && ticket == gen && ticket == turning;
    }

    /** 小説サイトの話の終わりなら、次の話を頼む。頼んだ(待っている)なら true */
    private synchronized boolean turnPage(int my) {
        if (follower == null || book == null || !book.web()) return false;
        if (turning != my) {
            turning = my;
            forward = true;
            follower.turn(my, book.key);
        }
        return true;
    }

    /** 次の話が取れた。最初から読み続ける */
    synchronized void follow(int ticket, Book b) {
        if (!waiting(ticket)) return;
        b.pageSize = book.pageSize;
        book = b;
        announce = turning == gen && forward;
        turning = -1;
        notebook.moved(book, true);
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
        load(b, pageSize, newRate, false);
    }

    /** resume=本棚などから続きを聴く */
    synchronized void load(Book b, int pageSize, float newRate, boolean resume) {
        stop("");
        announce = false;
        book = b;
        book.pageSize = pageSize;
        rate = newRate;
        notebook.opened(book, resume);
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

    synchronized void talk(boolean on) {
        if (on == talk) return;
        talk = on;
        if (playing && turning != gen) restart();
    }

    // ---- 声と音 ----

    /** 読み上げの部品・声・高さ。変わったら、いまの文から読み直す */
    synchronized void voice(String newEngine, String newVoice, float newPitch) {
        if (newEngine.equals(engine) && newVoice.equals(voice) && newPitch == pitch) return;
        engine = newEngine;
        voice = newVoice;
        pitch = newPitch;
        boolean again = playing && turning != gen;
        if (again) {
            ++gen;
            speaker.hush();
        }
        if (!previewing) speech.use(engine, voice, pitch);
        if (again) restart();
    }

    synchronized void chime(boolean on, int volume) {
        chime = on;
        chimeVolume = volume;
    }

    /** 声の試し聴き(say)や、次の話の音(say が null)を1回鳴らす。出力先の決まりは読み上げと同じ */
    void preview(final String say, final String tryEngine, final String tryVoice, final float tryPitch, final float tryRate) {
        stop("");
        synchronized (this) {
            routes.remember();
            if (routes.pick() == null) {
                reason = "no_output";
                tellState();
                return;
            }
            if (!focus.take()) {
                reason = "focus";
                tellState();
                return;
            }
            reason = "";
            previewing = true;
            final int my = ++gen;
            if (say != null) speech.use(tryEngine, tryVoice, tryPitch);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    sample(my, say, tryRate);
                }
            }, "nv-play").start();
        }
    }

    private void sample(final int my, String say, float r) {
        Speaker.Session session = new Speaker.Session() {
            @Override
            public boolean alive() {
                return my == gen;
            }

            @Override
            public void routeLost() {
                stop("route");
            }
        };
        String bad = null;
        if (say == null) {
            File f = chimeFile();
            if (f != null) bad = speaker.play(f, session);
        } else {
            Wanted wanted = new Wanted() {
                @Override
                public boolean still() {
                    return my == gen;
                }
            };
            Speech.Job job = null;
            if (speech.ready(wanted)) {
                synchronized (this) {
                    if (my == gen) job = speech.make(say, r, null);
                }
            }
            if (job != null && speech.await(job, wanted)) {
                bad = speaker.play(job.file, session);
                speech.forget(job);
            } else {
                bad = "tts";
            }
        }
        synchronized (this) {
            if (my != gen) return;
            previewing = false;
            focus.drop();
            speech.use(engine, voice, pitch);
            if (bad != null) reason = bad;
            tellState();
        }
    }

    private File chimeFile() {
        File f = new File(ctx.getCacheDir(), "chime.wav");
        return Chime.write(f, chimeVolume) ? f : null;
    }

    /** 端末の読み上げの部品と声の一覧を作る(部品の準備を待つので、別の流れから呼ぶ) */
    void voices(VoiceList to) {
        synchronized (this) {
            speech.use(engine, voice, pitch);
        }
        speech.ready(new Wanted() {
            @Override
            public boolean still() {
                return true;
            }
        });
        to.got(speech.engines(), speech.voices());
    }

    interface VoiceList {
        void got(List<String[]> engines, List<String> voices);
    }

    // ---- 読み方の辞書 ----

    /** work=true なら、いま開いている作品だけの分。開いていなければ null */
    synchronized JSONArray words(boolean work) {
        if (work && book == null) return null;
        return words.list(work ? WorkId.of(book.key) : null);
    }

    synchronized void word(boolean work, String word, String reading, String from) {
        if (work && book == null) return;
        words.put(work ? WorkId.of(book.key) : null, word, reading, from);
        if (playing && turning != gen) restart();
    }

    // ---- 記録 ----

    /** 記録に触るのは、読み上げと同じ鍵の中だけ */
    interface Use {
        void use(Notebook n);
    }

    synchronized void records(Use u) {
        u.use(notebook);
    }

    synchronized void mark() {
        if (book != null) notebook.marks.toggle(book, System.currentTimeMillis());
        tellState();
    }

    synchronized boolean marked() {
        return book != null && notebook.marks.on(book);
    }

    // ---- 眠るまで ----

    synchronized void sleep(String mode, int minutes) {
        sleep.set(mode, minutes, SystemClock.elapsedRealtime());
        tellState();
    }

    synchronized String sleepMode() {
        return sleep.mode();
    }

    synchronized int sleepLeft() {
        return sleep.left(SystemClock.elapsedRealtime());
    }

    // ---- ページ ----

    synchronized void nextPage() {
        if (book == null) return;
        int was = book.chapter;
        if (book.nextPage()) {
            if (playing && book.chapter != was) announce = true;
            moved();
        } else if (playing) {
            // いまの音を止めて、次の話へ(すでに待っていれば何もしない)
            if (turning != gen && follower != null && book.web()) {
                ++gen;
                speaker.hush();
                speech.drop();
                turnPage(gen);
            }
        } else if (follower != null && book.web()) {
            follower.step(book.key);
        }
    }

    synchronized void prevPage() {
        if (book != null && book.prevPage()) moved();
    }

    /** 次の話(dir>0)・前の話(dir<0) */
    synchronized void chapter(int dir) {
        if (book == null) return;
        if (book.web()) {
            if (follower == null) return;
            boolean next = dir > 0;
            if (!next && !(follower instanceof Returner)) return;
            if (!playing) {
                if (next) follower.step(book.key);
                else ((Returner) follower).stepBack(book.key);
            } else if (turning != gen) {
                ++gen;
                speaker.hush();
                speech.drop();
                turning = gen;
                forward = next;
                if (next) follower.turn(gen, book.key);
                else ((Returner) follower).turnBack(gen, book.key);
            }
            return;
        }
        int to = book.chapterToward(dir);
        if (to < 0) {
            if (dir > 0) return;
            to = book.chapter;
        }
        book.moveTo(to, 0);
        announce = playing && dir > 0;
        moved();
    }

    synchronized void jump(int c, int s) {
        if (book == null) return;
        book.moveTo(c, s);
        moved();
    }

    private void moved() {
        notebook.moved(book, playing);
        if (playing) restart();
        tellState();
    }

    // ---- 再生と停止 ----

    synchronized void play() {
        if (book == null || playing) return;
        routes.remember();
        if (routes.pick() == null) {
            reason = "no_output";
            tellState();
            return;
        }
        if (!focus.take()) {
            reason = "focus";
            tellState();
            return;
        }
        if (previewing) {
            previewing = false;
            focus.drop();
            focus.take();
        }
        playing = true;
        announce = false;
        reason = "";
        // 止めている間に時間がきていたタイマーは、もう使わない
        if (sleep.due(SystemClock.elapsedRealtime())) sleep.clear();
        notebook.heard(book);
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
        speaker.hush();
        synchronized (this) {
            boolean was = playing;
            playing = false;
            if (previewing) {
                previewing = false;
                focus.drop();
                speech.use(engine, voice, pitch);
            }
            announce = false;
            gen++;
            turning = -1;
            speaker.hush();
            speech.drop();
            if (wake.isHeld()) wake.release();
            if (was) {
                reason = why;
                if ("sleep".equals(why)) sleep.clear();
                if (book != null) notebook.heard(book);
                focus.drop();
                tellState();
            }
        }
    }

    private synchronized void restart() {
        final int my = ++gen;
        speaker.hush();
        speech.drop();
        speech.use(engine, voice, pitch);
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

    private void loop(final int my) {
        Wanted wanted = wanted(my);
        Speaker.Session session = session(my);
        if (!speech.ready(wanted)) {
            if (alive(my)) stop("tts");
            return;
        }
        String end = "end";
        while (alive(my)) {
            String say;
            String next = null;
            List<Talk.Part> parts;
            List<Talk.Part> nextParts = null;
            float r;
            File sound = null;
            synchronized (this) {
                if (!alive(my)) return;
                if (sleep.due(SystemClock.elapsedRealtime())) {
                    end = "sleep";
                    break;
                }
                String id = WorkId.of(book.key);
                say = words.apply(id, book.current());
                parts = talk && say.length() > 0 ? words.apply(id, book.parts(book.chapter, book.sentence)) : null;
                int[] n = book.following(book.chapter, book.sentence);
                if (n != null) {
                    next = words.apply(id, book.sayAt(n[0], n[1]));
                    if (talk) nextParts = words.apply(id, book.parts(n[0], n[1]));
                }
                r = rate;
                if (announce && chime && chimeVolume > 0) sound = chimeFile();
                announce = false;
            }
            if (sound != null) {
                String bad = speaker.play(sound, session);
                if (bad != null) {
                    if (alive(my)) stop(bad);
                    return;
                }
                if (!alive(my)) return;
            }
            if (say.length() > 0) {
                Speech.Job job = synth(say, r, parts, my);
                if (next != null && next.length() > 0) synth(next, r, nextParts, my);
                boolean made = job != null && speech.await(job, wanted);
                if (!made && parts != null && alive(my)) {
                    // 声を分けて作れない端末では、1つの声で読む
                    job = synth(say, r, null, my);
                    made = job != null && speech.await(job, wanted);
                }
                if (!made) {
                    if (alive(my)) stop("tts");
                    return;
                }
                String bad = speaker.play(job.file, session);
                speech.forget(job);
                if (bad != null) {
                    if (alive(my)) stop(bad);
                    return;
                }
            }
            synchronized (this) {
                if (!alive(my)) return;
                int was = book.chapter;
                if (!book.advance()) {
                    if (sleep.atChapterEnd()) end = "sleep";
                    else if (turnPage(my)) return;
                    break;
                }
                notebook.moved(book, true);
                if (book.chapter != was) announce = true;
                tellState();
                if (sleep.atChapterEnd() && book.chapter != was) {
                    end = "sleep";
                    break;
                }
            }
        }
        if (alive(my)) stop(end);
    }

    private Wanted wanted(final int my) {
        return new Wanted() {
            @Override
            public boolean still() {
                return alive(my);
            }
        };
    }

    private Speaker.Session session(final int my) {
        return new Speaker.Session() {
            @Override
            public boolean alive() {
                return Player.this.alive(my);
            }

            @Override
            public void routeLost() {
                stop("route");
            }
        };
    }

    /** 止めた後や操作の後の古い流れには、音声ファイル作りを頼ませない */
    private synchronized Speech.Job synth(String say, float r, List<Talk.Part> parts, int my) {
        return alive(my) ? speech.make(say, r, parts) : null;
    }

    // ---- 出力先 ----

    List<Routes.Out> outputs() {
        return routes.list();
    }

    void setAllowed(String key, boolean on) {
        routes.allow(key, on);
        // 鳴っている最中に『鳴らさない』へ変えたら、次の確かめを待たずに止める
        if (playing && !on) stop("route");
        tellOutputs();
    }
}
