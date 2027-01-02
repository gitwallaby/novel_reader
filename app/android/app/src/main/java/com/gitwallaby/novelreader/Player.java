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
import java.util.List;
import org.json.JSONArray;

/**
 * 読み上げの進行役。作品と再生・停止を持ち、部品をつないで順番を決める:
 * Run(番号と状態) / Reading(読み上げの流れ) / Audition(試し聴き) / Moves(ページ・話の移動) / Episodes(サイトの次の話) / Style(読み方の選択) / Listeners(知らせ)
 * Speech(文→音声ファイル) / Speaker(自分の AudioTrack で鳴らす) / Routes(出力先) / Focus(他の音) / Notebook(続きの場所・本棚・履歴・しおり) / Words(読み方の辞書) / Sleep(眠るまで)。
 * 鍵は Player ひとつ。部品の中の値を変えるのは、この鍵の中だけ。
 * 端末の読み上げは音声ファイル作りだけに使うので、出力先を指定でき、確かめてから鳴らせる。
 * 画面(WebView)が止まっていても、ここだけで次の文・次の話へ進む。
 */
final class Player implements Reading.Host, Audition.Host, Moves.Host {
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
    private final Run run = new Run();
    private final Style style;
    private final Listeners listeners;
    private final Episodes episodes = new Episodes(run);
    private final Reading reading;
    private final Audition audition;
    private final Moves moves;
    private final PowerManager.WakeLock wake;

    private Book book;
    volatile boolean hidden = false;
    /** 通知に作品名と話の名前を出す(初めは出さない)。変えるのは titles() だけ */
    volatile boolean titles = false;

    private Player(Context c) {
        ctx = c;
        Handler main = new Handler(Looper.getMainLooper());
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        SharedPreferences prefs = c.getSharedPreferences("nv", Context.MODE_PRIVATE);
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "novelreader:play");
        wake.setReferenceCounted(false);
        listeners = new Listeners(this, main);
        style = new Style(ctx);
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
        reading = new Reading(this, this, run, speech, speaker, words, sleep, notebook, style);
        audition = new Audition(this, this, run, speech, speaker, routes, focus, style);
        moves = new Moves(this, run, episodes, reading, speech, speaker, notebook);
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
                listeners.outputs();
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                for (AudioDeviceInfo d : removed) {
                    if (d.getId() == speaker.targetId()) stop("route");
                }
                listeners.outputs();
            }
        }, main);
        routes.remember();
    }

    void addListener(Listener l) {
        listeners.add(l);
    }

    void removeListener(Listener l) {
        listeners.remove(l);
    }

    @Override
    public void changed() {
        listeners.state();
    }

    // ---- 作品と現在地 ----

    @Override
    public synchronized Book book() {
        return book;
    }

    boolean playing() {
        return run.playing;
    }

    String reason() {
        return run.reason;
    }

    synchronized void setFollower(Follower f) {
        episodes.follower(f);
    }

    /** 次の話を開くのを、まだ待っているか */
    boolean waiting(int ticket) {
        return episodes.waiting(ticket);
    }

    /** となりの話が開くのを待っているか */
    boolean turning() {
        return episodes.pending();
    }

    @Override
    public synchronized boolean turnPage(int my) {
        if (!episodes.atEnd(my, book)) return false;
        changed();
        return true;
    }

    /** 頼んだ話が取れた。読み上げ中なら読み続け、止まっていれば、いまの場所をそこへ置くだけ */
    synchronized void follow(int ticket, Book b) {
        if (!waiting(ticket)) return;
        b.pageSize = book.pageSize;
        book = b;
        boolean last = episodes.arrived();
        if (last) book.moveTo(0, book.sentenceCount() - 1);
        notebook.moved(book, run.playing);
        if (!run.playing) {
            changed();
            return;
        }
        reading.announce = !last;
        wake.acquire(4 * 60 * 60 * 1000L);
        restart();
        changed();
    }

    void followFailed(int ticket, String why) {
        synchronized (this) {
            if (!waiting(ticket)) return;
            if (!run.playing) {
                episodes.clear();
                changed();
                return;
            }
        }
        stop(why);
    }

    synchronized void load(Book b, int pageSize, float newRate) {
        load(b, pageSize, newRate, false);
    }

    /** resume=本棚などから続きを聴く */
    synchronized void load(Book b, int pageSize, float newRate, boolean resume) {
        stop("");
        reading.announce = false;
        book = b;
        book.pageSize = pageSize;
        style.rate = newRate;
        notebook.opened(book, resume);
        changed();
    }

    // ---- 読み方の選択 ----

    synchronized void options(int pageSize, float newRate, boolean hide) {
        hidden = hide;
        if (book != null) book.pageSize = pageSize;
        if (newRate != style.rate) {
            style.rate = newRate;
            rereadIfPlaying();
        }
        changed();
    }

    synchronized void talk(boolean on) {
        if (on == style.talk) return;
        style.talk = on;
        rereadIfPlaying();
    }

    /** 読み上げの部品・声・高さ。変わったら、いまの文から読み直す */
    synchronized void voice(String newEngine, String newVoice, float newPitch) {
        if (newEngine.equals(style.engine) && newVoice.equals(style.voice) && newPitch == style.pitch) return;
        style.engine = newEngine;
        style.voice = newVoice;
        style.pitch = newPitch;
        boolean again = run.playing && !episodes.pending();
        if (again) {
            run.next();
            speaker.hush();
        }
        if (!audition.active()) style.apply(speech);
        if (again) restart();
    }

    synchronized void chime(boolean start, boolean end, int volume) {
        style.chime = start;
        style.chimeEnd = end;
        style.chimeVolume = volume;
    }

    /** 通知の作品名を出す・隠す。先に覚えてから知らせるので、通知が古いまま残らない */
    synchronized void titles(boolean on) {
        if (on == titles) return;
        titles = on;
        changed();
    }

    /** アプリが画面から消えた。通知の作品名も隠す */
    synchronized void hideTitles() {
        titles(false);
    }

    // ---- 試し聴き ----

    /** 声の試し聴き(say)や、読み始め・読み終わりの音(say が null)を1回鳴らす */
    void preview(String say, String tryEngine, String tryVoice, float tryPitch, float tryRate) {
        stop("");
        synchronized (this) {
            audition.start(say, tryEngine, tryVoice, tryPitch, tryRate);
        }
    }

    /** 端末の読み上げの部品と声の一覧を作る(部品の準備を待つので、別の流れから呼ぶ) */
    void voices(VoiceList to) {
        synchronized (this) {
            style.apply(speech);
        }
        speech.ready(new Wanted() {
            @Override
            public boolean still() {
                return true;
            }
        });
        to.got(speech.engines(), speech.voices(), speech.standard());
    }

    interface VoiceList {
        /** standard=声を選ばないときに使われる声の名前(分からなければ空) */
        void got(List<String[]> engines, List<String> voices, String standard);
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
        rereadIfPlaying();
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
        changed();
    }

    synchronized boolean marked() {
        return book != null && notebook.marks.on(book);
    }

    // ---- 眠るまで ----

    synchronized void sleep(String mode, int minutes) {
        sleep.set(mode, minutes, SystemClock.elapsedRealtime());
        changed();
    }

    synchronized String sleepMode() {
        return sleep.mode();
    }

    synchronized int sleepLeft() {
        return sleep.left(SystemClock.elapsedRealtime());
    }

    // ---- 移動 ----

    synchronized void nextPage() {
        moves.nextPage();
    }

    synchronized void prevPage() {
        moves.prevPage();
    }

    /** 次の文(dir>0)・前の文(dir<0) */
    synchronized void sentence(int dir) {
        moves.sentence(dir);
    }

    /** from=見えている所の基準の文(-1 なら いまの文)から、次の文・前の文 */
    synchronized void sentence(int dir, int from) {
        moves.sentence(dir, from);
    }

    /** 次の話(dir>0)・前の話(dir<0) */
    synchronized void chapter(int dir) {
        moves.chapter(dir);
    }

    synchronized void jump(int c, int s) {
        jump(c, s, false);
    }

    /** cue=文を押した・目次で選んだ(読み上げ中でも、読み始めの音から) */
    synchronized void jump(int c, int s, boolean cue) {
        if (cue) reading.announce = true;
        moves.jump(c, s);
    }

    // ---- 再生と停止 ----

    synchronized void play() {
        if (book == null || run.playing) return;
        routes.remember();
        if (routes.pick() == null) {
            run.reason = "no_output";
            changed();
            return;
        }
        if (!focus.take()) {
            run.reason = "focus";
            changed();
            return;
        }
        if (audition.end()) {
            focus.drop();
            focus.take();
        }
        run.playing = true;
        reading.announce = true;
        run.reason = "";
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
        changed();
    }

    synchronized void pause() {
        stop("");
    }

    /** 止める。why は画面に出す理由(""=自分で止めた) */
    @Override
    public void stop(String why) {
        speaker.hush();
        synchronized (this) {
            boolean was = run.playing;
            boolean asked = episodes.pending();
            run.playing = false;
            if (audition.end()) {
                focus.drop();
                style.apply(speech);
            }
            reading.announce = false;
            run.next();
            episodes.clear();
            speaker.hush();
            speech.drop();
            if (wake.isHeld()) wake.release();
            if (was) {
                run.reason = why;
                if ("sleep".equals(why)) sleep.clear();
                if (book != null) notebook.heard(book);
                focus.drop();
            }
            if (was || asked) changed();
        }
    }

    /** 再生中なら読み直す。次の話を待っている間はそのまま(開いた話から新しい選択になる) */
    private void rereadIfPlaying() {
        if (run.playing && !episodes.pending()) restart();
    }

    @Override
    public synchronized void restart() {
        int my = run.next();
        speaker.hush();
        speech.drop();
        style.apply(speech);
        reading.start(my);
    }

    // ---- 出力先 ----

    List<Routes.Out> outputs() {
        return routes.list();
    }

    void setAllowed(String key, boolean on) {
        routes.allow(key, on);
        // 鳴っている最中に『鳴らさない』へ変えたら、次の確かめを待たずに止める
        if (run.playing && !on) stop("route");
        listeners.outputs();
    }
}
