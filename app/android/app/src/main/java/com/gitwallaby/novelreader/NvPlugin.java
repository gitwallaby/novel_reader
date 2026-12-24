package com.gitwallaby.novelreader;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 画面(index.html)と読み上げの本体をつなぐ部品。
 * fetch / load / play / pause / nextPage / prevPage / jump / options / status / outputs / setOutput
 * イベント: state, outputs
 */
@CapacitorPlugin(name = "Nv")
public class NvPlugin extends Plugin implements Player.Listener {
    private Player player;
    private boolean askedNotif = false;

    @Override
    public void load() {
        player = Player.get(getContext());
        player.addListener(this);
    }

    @Override
    protected void handleOnDestroy() {
        if (player != null) player.removeListener(this);
        super.handleOnDestroy();
    }

    @PluginMethod
    public void fetch(final PluginCall call) {
        final String url = call.getString("url", "");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSObject o = new JSObject();
                    o.put("html", Fetcher.html(new File(getContext().getFilesDir(), "books"), url));
                    call.resolve(o);
                } catch (Exception e) {
                    call.reject("読み込めません");
                }
            }
        }, "nv-fetch").start();
    }

    /** 画面の load という名前は Plugin の load() と重なるので、open にしている */
    @PluginMethod
    public void open(PluginCall call) {
        try {
            JSONArray chapters = call.getData().getJSONArray("chapters");
            List<Book.Chapter> list = new ArrayList<Book.Chapter>();
            for (int i = 0; i < chapters.length(); i++) {
                JSONObject c = chapters.getJSONObject(i);
                JSONArray say = c.getJSONArray("say");
                String[] a = new String[say.length()];
                for (int k = 0; k < a.length; k++) a[k] = say.getString(k);
                list.add(new Book.Chapter(c.optString("title", ""), a));
            }
            String key = call.getString("key", "");
            player.hidden = Boolean.TRUE.equals(call.getBoolean("hidden", false));
            Book now = player.book();
            // 再生中に画面だけが作り直されたときは、読み上げを止めずに続ける
            if (now == null || !now.key.equals(key) || now.chapterCount() != list.size()) {
                player.load(new Book(key, call.getString("title", ""), list), pageSize(call), rate(call));
            } else {
                player.options(pageSize(call), rate(call), player.hidden);
            }
            call.resolve(state());
        } catch (Exception e) {
            call.reject("作品を開けません");
        }
    }

    private static int pageSize(PluginCall call) {
        return Math.max(1, Math.min(10, call.getInt("pageSize", 3)));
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

    @PluginMethod
    public void jump(PluginCall call) {
        player.jump(call.getInt("chapter", 0), call.getInt("sentence", 0));
        call.resolve(state());
    }

    @PluginMethod
    public void options(PluginCall call) {
        player.options(pageSize(call), rate(call), Boolean.TRUE.equals(call.getBoolean("hidden", false)));
        call.resolve(state());
    }

    @PluginMethod
    public void status(PluginCall call) {
        call.resolve(state());
    }

    @PluginMethod
    public void outputs(PluginCall call) {
        call.resolve(outputList());
    }

    @PluginMethod
    public void setOutput(PluginCall call) {
        player.setAllowed(call.getString("key", ""), Boolean.TRUE.equals(call.getBoolean("allowed", false)));
        call.resolve(outputList());
    }

    private JSObject state() {
        JSObject o = new JSObject();
        Book b = player.book();
        o.put("key", b == null ? "" : b.key);
        o.put("chapter", b == null ? 0 : b.chapter);
        o.put("sentence", b == null ? 0 : b.sentence);
        o.put("playing", player.playing());
        o.put("reason", player.reason());
        return o;
    }

    private JSObject outputList() {
        JSArray a = new JSArray();
        for (Player.Out out : player.outputs()) {
            JSObject o = new JSObject();
            o.put("key", out.key);
            o.put("name", out.name);
            o.put("kind", out.kind);
            o.put("connected", out.connected);
            o.put("allowed", out.allowed);
            a.put(o);
        }
        JSObject r = new JSObject();
        r.put("list", a);
        return r;
    }

    @Override
    public void onState() {
        notifyListeners("state", state());
    }

    @Override
    public void onOutputs() {
        notifyListeners("outputs", outputList());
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
