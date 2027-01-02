package com.gitwallaby.novelreader;

import android.Manifest;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import androidx.activity.OnBackPressedCallback;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.util.List;
import org.json.JSONObject;

/**
 * 画面(index.html)と読み上げの本体をつなぐ部品。
 * fetch / open / resume / work / text / play / pause / nextPage / prevPage / sentence / chapter / jump / options / status / outputs / setOutput
 * voices / preview / previewChime / words / setWord / siteFocus
 * lists / learn / forget / mark / unmark / sleep / catchBack
 * siteOpen / siteRect / siteAway / siteBack / siteClose / sitePlay / siteContents / narouInfo / shield
 * イベント: state, outputs, back(端末の『戻る』), site(ページが開いた), siteFail(続きを取れない), siteLeave(戻るで閉じる),
 *           siteDrag(サイトの画面をなぞった), siteTap(本文の文を押した)
 */
@CapacitorPlugin(name = "Nv")
public class NvPlugin extends Plugin implements Player.Listener, SiteView.Listener {
    private Player player;
    private SiteView site;
    private SiteToc toc;
    private Library library;
    private OnBackPressedCallback back;
    private boolean askedNotif = false;

    @Override
    public void load() {
        player = Player.get(getContext());
        player.addListener(this);
        library = new Library(books());
        back = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                notifyListeners("back", new JSObject());
            }
        };
        getActivity().getOnBackPressedDispatcher().addCallback(getActivity(), back);
    }

    private File books() {
        return new File(getContext().getFilesDir(), "books");
    }

    private static boolean on(PluginCall call, String name) {
        return Boolean.TRUE.equals(call.getBoolean(name, false));
    }

    /** 画面から毎回いっしょに届く、読み方の設定 */
    private void prefer(PluginCall call) {
        player.titles(on(call, "titles"));
        player.options(pageSize(call), rate(call), on(call, "hidden"));
        player.talk(on(call, "talk"));
        player.voice(call.getString("engine", ""), call.getString("voice", ""), pitch(call));
        chime(call);
    }

    private void chime(PluginCall call) {
        player.chime(on(call, "chime"), on(call, "chimeEnd"), call.getInt("chimeVolume", 40));
    }

    private static float pitch(PluginCall call) {
        return Math.max(0.5f, Math.min(1.8f, call.getFloat("pitch", 1.0f)));
    }

    /** 作品を読み上げの側に置いて、頼まれた場所へ移り、頼まれていれば聴き始める */
    private void start(PluginCall call, Book b, boolean resume) {
        Book now = player.book();
        boolean same = now != null && now.key.equals(b.key) && now.chapterCount() == b.chapterCount()
                && (!b.web() || now.sentenceCount() == b.sentenceCount());
        // 再生中に画面だけが作り直されたときは、読み上げを止めずに続ける
        if (!same) player.load(b, pageSize(call), rate(call), resume);
        else if (resume && !b.web() && !player.playing() && now.atEnd()) player.jump(0, 0);
        prefer(call);
        if (call.getData().has("sentence")) player.jump(call.getInt("chapter", 0), call.getInt("sentence", 0), on(call, "cue"));
        if (on(call, "play")) {
            askNotifOnce();
            player.play();
        }
    }

    @Override
    protected void handleOnDestroy() {
        if (player != null) player.removeListener(this);
        if (toc != null) toc.cancel();
        toc = null;
        if (site != null) site.destroy();
        site = null;
        super.handleOnDestroy();
    }

    /** 画面から消えたら、通知の作品名を隠す(画面の側も自分で隠す) */
    @Override
    protected void handleOnStop() {
        if (player != null) player.hideTitles();
        super.handleOnStop();
    }

    /** アプリ一覧で中身を隠す。on を渡すと切り替える。返事はいまの状態 */
    @PluginMethod
    public void shield(final PluginCall call) {
        ui(new Runnable() {
            @Override
            public void run() {
                if (call.getData().has("on")) Shield.set(getActivity(), on(call, "on"));
                JSObject o = new JSObject();
                o.put("on", Shield.on(getContext()));
                call.resolve(o);
            }
        });
    }

    @PluginMethod
    public void fetch(final PluginCall call) {
        final String url = call.getString("url", "");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSObject o = new JSObject();
                    o.put("html", Fetcher.html(books(), url, on(call, "kept")));
                    call.resolve(o);
                } catch (Exception e) {
                    call.reject("読み込めません");
                }
            }
        }, "nv-fetch").start();
    }

    /**
     * 話と文に分けた作品を開き、次からのために端末に置く。
     * 画面の load という名前は Plugin の load() と重なるので、open にしている
     */
    @PluginMethod
    public void open(PluginCall call) {
        try {
            Book b = Library.book(call.getData());
            library.save(workOnly(call.getData()));
            start(call, b, on(call, "resume"));
            call.resolve(Reply.work(player));
        } catch (Exception e) {
            call.reject("作品を開けません");
        }
    }

    private static JSONObject workOnly(JSONObject o) {
        JSONObject w = new JSONObject();
        for (String name : new String[] { "key", "title", "author", "info", "chapters" }) Json.put(w, name, o.opt(name));
        return w;
    }

    /** 端末に置いてある作品の続きを聴く。置いてなければ missing(画面が取ってきて open する) */
    @PluginMethod
    public void resume(PluginCall call) {
        String key = call.getString("key", "");
        Book now = player.book();
        Book b = now != null && now.key.equals(key) ? now : library.open(key);
        if (b == null) {
            JSObject o = new JSObject();
            o.put("missing", true);
            call.resolve(o);
            return;
        }
        start(call, b, true);
        call.resolve(Reply.work(player));
    }

    /** いま開いている作品 */
    @PluginMethod
    public void work(PluginCall call) {
        call.resolve(Reply.work(player));
    }

    @PluginMethod
    public void text(PluginCall call) {
        call.resolve(Reply.text(player.book(), call.getInt("chapter", 0)));
    }

    // ---- 本棚・履歴・しおり ----

    @PluginMethod
    public void lists(PluginCall call) {
        call.resolve(Reply.lists(player));
    }

    /** 本棚ができる前に読んだ作品を、端末の控えから本棚へ足す */
    @PluginMethod
    public void learn(final PluginCall call) {
        try {
            final Book b = Library.book(call.getData());
            library.save(workOnly(call.getData()));
            player.records(new Player.Use() {
                @Override
                public void use(Notebook n) {
                    n.learned(b, call.getInt("at", 1));
                }
            });
            call.resolve(Reply.lists(player));
        } catch (Exception e) {
            call.reject("足せません");
        }
    }

    /** 本棚から外す。続きの場所としおりは残す */
    @PluginMethod
    public void forget(final PluginCall call) {
        final String id = call.getString("id", "");
        library.remove(id);
        player.records(new Player.Use() {
            @Override
            public void use(Notebook n) {
                n.shelf.forget(id);
            }
        });
        call.resolve(Reply.lists(player));
    }

    @PluginMethod
    public void mark(PluginCall call) {
        player.mark();
        call.resolve(state());
    }

    @PluginMethod
    public void unmark(final PluginCall call) {
        player.records(new Player.Use() {
            @Override
            public void use(Notebook n) {
                n.marks.remove(call.getString("id", ""));
            }
        });
        call.resolve(Reply.lists(player));
    }

    /** 眠るまで。mode=off / min(minutes 分) / end(話の終わり) */
    @PluginMethod
    public void sleep(PluginCall call) {
        player.sleep(call.getString("mode", Sleep.OFF), call.getInt("minutes", 0));
        call.resolve(state());
    }

    /** 端末の『戻る』を画面で受けるか(聴く画面にいる間だけ) */
    @PluginMethod
    public void catchBack(final PluginCall call) {
        ui(new Runnable() {
            @Override
            public void run() {
                back.setEnabled(on(call, "on"));
            }
        });
        call.resolve();
    }

    // ---- 再生 ----

    private static int pageSize(PluginCall call) {
        return Math.max(0, Math.min(10, call.getInt("pageSize", 0)));
    }

    private static float rate(PluginCall call) {
        return Math.max(0.5f, Math.min(3.0f, call.getFloat("rate", 1.0f)));
    }

    @PluginMethod
    public void play(PluginCall call) {
        askNotifOnce();
        player.play();
        call.resolve(state());
    }

    @PluginMethod
    public void pause(PluginCall call) {
        player.pause();
        call.resolve(state());
    }

    @PluginMethod
    public void nextPage(PluginCall call) {
        player.nextPage();
        call.resolve(state());
    }

    @PluginMethod
    public void prevPage(PluginCall call) {
        player.prevPage();
        call.resolve(state());
    }

    /** 次の文(dir=1)・前の文(dir=-1)を1つだけ */
    @PluginMethod
    public void sentence(PluginCall call) {
        player.sentence(call.getInt("dir", 1), call.getInt("from", -1));
        call.resolve(state());
    }

    /** 次の話・前の話。サイトを開いていて読み上げていないときは、表示中のページのリンクを1回押す */
    @PluginMethod
    public void chapter(final PluginCall call) {
        final int dir = call.getInt("dir", 1);
        ui(new Runnable() {
            @Override
            public void run() {
                Book b = player.book();
                boolean reading = player.playing() && b != null && b.web() && site != null
                        && site.showing(b.key.substring(Book.WEB.length()));
                if (site != null && site.visible() && !reading) {
                    player.pause();
                    site.step(dir > 0);
                } else {
                    player.chapter(dir);
                }
                call.resolve(state());
            }
        });
    }

    /** 読んでいる文を、サイトの画面の真ん中(low なら一番下)へ */
    @PluginMethod
    public void siteFocus(final PluginCall call) {
        ui(new Runnable() {
            @Override
            public void run() {
                if (site != null) site.focus(call.getString("url", ""), call.getInt("sentence", 0), on(call, "low"));
            }
        });
        call.resolve();
    }

    // ---- 声と音 ----

    @PluginMethod
    public void voices(final PluginCall call) {
        player.voice(call.getString("engine", ""), call.getString("voice", ""), pitch(call));
        new Thread(new Runnable() {
            @Override
            public void run() {
                player.voices(new Player.VoiceList() {
                    @Override
                    public void got(List<String[]> engines, List<String> voices, String standard) {
                        call.resolve(Reply.voices(engines, voices, standard));
                    }
                });
            }
        }, "nv-voices").start();
    }

    /** 声の試し聴き */
    @PluginMethod
    public void preview(PluginCall call) {
        player.preview("これは、この声の試し聴きです。今日は少し、遠くまで歩きました。", call.getString("engine", ""),
                call.getString("voice", ""), pitch(call), rate(call));
        call.resolve(state());
    }

    /** 読み始め・読み終わりの音を鳴らしてみる */
    @PluginMethod
    public void previewChime(PluginCall call) {
        chime(call);
        player.preview(null, "", "", 1f, 1f);
        call.resolve(state());
    }

    // ---- 読み方の辞書 ----

    @PluginMethod
    public void words(PluginCall call) {
        call.resolve(Reply.words(player));
    }

    @PluginMethod
    public void setWord(PluginCall call) {
        player.word("work".equals(call.getString("scope", "")), call.getString("word", ""),
                call.getString("reading", ""), call.getString("from", ""));
        call.resolve(Reply.words(player));
    }

    @PluginMethod
    public void jump(PluginCall call) {
        player.jump(call.getInt("chapter", 0), call.getInt("sentence", 0), on(call, "cue"));
        call.resolve(state());
    }

    @PluginMethod
    public void options(final PluginCall call) {
        final boolean hidden = on(call, "hidden");
        prefer(call);
        ui(new Runnable() {
            @Override
            public void run() {
                if (site != null) site.hidden(hidden);
            }
        });
        call.resolve(state());
    }

    // ---- 小説サイト ----

    private void ui(Runnable r) {
        getActivity().runOnUiThread(r);
    }

    /** top=登録したサイトの最初のページを開く。url=前に読んでいた話を開いて、続きを聴く。hosts=開いてよい所 */
    @PluginMethod
    public void siteOpen(final PluginCall call) {
        JSArray list = call.getArray("hosts", new JSArray());
        String[] hosts = new String[list.length()];
        for (int i = 0; i < hosts.length; i++) hosts[i] = list.optString(i, "");
        SiteView.allow(hosts);
        final String page = SiteView.clean(call.getString("url", ""));
        final String top = SiteView.clean(call.getString("top", ""));
        String first = page.length() > 0 ? page : top;
        if (!SiteView.allowedHost(Uri.parse(first))) {
            call.reject("サイトを開けません");
            return;
        }
        player.pause();
        ui(new Runnable() {
            @Override
            public void run() {
                try {
                    if (site == null) {
                        site = new SiteView(getActivity(), getBridge().getWebView(), player, NvPlugin.this);
                    }
                    if (page.length() == 0) site.open(top, on(call, "hidden"));
                    else site.resume(page, on(call, "hidden"), resumed(call));
                    call.resolve(state());
                } catch (Exception e) {
                    call.reject("サイトを開けません");
                }
            }
        });
    }

    private SiteView.Got resumed(final PluginCall call) {
        return new SiteView.Got() {
            @Override
            public void got(Book b) {
                if (b == null) notifyListeners("siteFail", new JSObject());
                else start(call, b, true);
            }
        };
    }

    /** x, y, w, h は画面(index.html)の中の位置と大きさ、dpr はその1点が端末の何点か */
    @PluginMethod
    public void siteRect(final PluginCall call) {
        ui(new Runnable() {
            @Override
            public void run() {
                if (site == null) return;
                float d = call.getFloat("dpr", 1f);
                site.rect(call.getFloat("x", 0f) * d, call.getFloat("y", 0f) * d,
                        Math.round(call.getFloat("w", 0f) * d), Math.round(call.getFloat("h", 0f) * d));
            }
        });
        call.resolve();
    }

    /** 目次の一覧を重ねている間は、サイトのページを隠す(on) */
    @PluginMethod
    public void siteAway(final PluginCall call) {
        ui(new Runnable() {
            @Override
            public void run() {
                if (site != null) site.away(on(call, "on"));
            }
        });
        call.resolve();
    }

    /** 作品の目次のページを読んで、話の一覧を返す(ページは画面に出さない) */
    @PluginMethod
    public void siteContents(final PluginCall call) {
        final String url = call.getString("url", "");
        if (!SiteView.allowedHost(Uri.parse(url))) {
            call.reject("取れない");
            return;
        }
        ui(new Runnable() {
            @Override
            public void run() {
                if (toc == null) toc = new SiteToc(getActivity());
                toc.read(url, new SiteToc.Got() {
                    @Override
                    public void got(String json) {
                        try {
                            call.resolve(new JSObject(json));
                        } catch (Exception e) {
                            call.reject("取れない");
                        }
                    }
                });
            }
        });
    }

    @PluginMethod
    public void siteBack(PluginCall call) {
        ui(new Runnable() {
            @Override
            public void run() {
                if (site != null) site.back();
            }
        });
        call.resolve();
    }

    /** 戻ったのを取り消す(進む) */
    @PluginMethod
    public void siteForward(PluginCall call) {
        ui(new Runnable() {
            @Override
            public void run() {
                if (site != null) site.forward();
            }
        });
        call.resolve();
    }

    @PluginMethod
    public void siteClose(PluginCall call) {
        player.pause();
        ui(new Runnable() {
            @Override
            public void run() {
                if (site != null) site.close();
            }
        });
        call.resolve(state());
    }

    /**
     * いま表示している話を読み上げる。同じ話なら続きから。
     * seen=手で動かしてある。画面の上の端に見えている文の次の文から(at=いまの文。まだ合っていれば続きから)
     * step=『前の文』『次の文』。同じ基準の文から1つ戻る・進む(鳴り出しはしない)
     */
    @PluginMethod
    public void sitePlay(final PluginCall call) {
        final int step = call.getInt("step", 0);
        if (step == 0) askNotifOnce();
        ui(new Runnable() {
            @Override
            public void run() {
                if (site == null) {
                    call.reject("取れない");
                    return;
                }
                site.read(new SiteView.Got() {
                    @Override
                    public void got(final Book b) {
                        if (b == null || site == null) {
                            call.reject("取れない");
                            return;
                        }
                        SiteView.Found from = new SiteView.Found() {
                            @Override
                            public void found(int sentence) {
                                start(call, b, false);
                                if (step != 0) {
                                    player.sentence(step, sentence);
                                } else {
                                    if (sentence >= 0) player.jump(0, sentence, true);
                                    player.play();
                                }
                                call.resolve(state());
                            }
                        };
                        if (on(call, "seen")) site.seen(call.getInt("at", -1), on(call, "low"), from);
                        else from.found(-1);
                    }
                });
            }
        });
    }

    /** なろうの公式 API。題名と話数だけ(画面で『使う』にしたときだけ呼ばれる) */
    @PluginMethod
    public void narouInfo(final PluginCall call) {
        final String url = call.getString("url", "");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    NarouApi.Info i = NarouApi.info(url);
                    JSObject o = new JSObject();
                    o.put("title", i == null ? "" : i.title);
                    o.put("episodes", i == null ? 0 : i.episodes);
                    call.resolve(o);
                } catch (Exception e) {
                    call.reject("取れない");
                }
            }
        }, "nv-api").start();
    }

    @Override
    public void onPage(String url, boolean canBack, boolean canForward) {
        JSObject o = new JSObject();
        o.put("url", url);
        o.put("canBack", canBack);
        o.put("canForward", canForward);
        notifyListeners("site", o);
    }

    @Override
    public void onLeave() {
        notifyListeners("siteLeave", new JSObject());
    }

    @Override
    public void onDrag() {
        notifyListeners("siteDrag", new JSObject());
    }

    @Override
    public void onTap(String url, int sentence) {
        JSObject o = new JSObject();
        o.put("url", url);
        o.put("sentence", sentence);
        notifyListeners("siteTap", o);
    }

    @PluginMethod
    public void status(PluginCall call) {
        call.resolve(state());
    }

    @PluginMethod
    public void outputs(PluginCall call) {
        call.resolve(Reply.outputs(player));
    }

    @PluginMethod
    public void setOutput(PluginCall call) {
        player.setAllowed(call.getString("key", ""), Boolean.TRUE.equals(call.getBoolean("allowed", false)));
        call.resolve(Reply.outputs(player));
    }

    private JSObject state() {
        return Reply.state(player);
    }

    @Override
    public void onState() {
        ui(new Runnable() {
            @Override
            public void run() {
                if (site != null) site.turning(player.turning());
            }
        });
        notifyListeners("state", state());
    }

    @Override
    public void onOutputs() {
        notifyListeners("outputs", Reply.outputs(player));
    }

    private void askNotifOnce() {
        if (askedNotif || Build.VERSION.SDK_INT < 33) return;
        askedNotif = true;
        try {
            if (getContext().checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                getActivity().requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, 9302);
            }
        } catch (Exception e) {
            // 許可の確認が出せなくても再生は続ける
        }
    }
}
