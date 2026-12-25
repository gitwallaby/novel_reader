package com.gitwallaby.novelreader;

import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 部品: 出力先の一覧と、どこなら鳴らしてよいか(決まりは Outputs) */
final class Routes {
    static final class Out {
        String key;
        String name;
        String kind;
        boolean connected;
        boolean allowed;
    }

    private final AudioManager am;
    private final SharedPreferences prefs;
    /** 持ち主(Player)と同じ鍵を使う */
    private final Object lock;

    Routes(AudioManager am, SharedPreferences prefs, Object lock) {
        this.am = am;
        this.prefs = prefs;
        this.lock = lock;
    }

    boolean allowed(AudioDeviceInfo d) {
        if (d == null) return false;
        String kind = Outputs.kind(d.getType());
        if (kind == null) return false;
        String key = Outputs.key(kind, String.valueOf(d.getProductName()));
        return prefs.getBoolean("allow:" + key, Outputs.defaultAllowed(kind));
    }

    void allow(String key, boolean on) {
        prefs.edit().putBoolean("allow:" + key, on).apply();
    }

    /** いまつながっていて、鳴らしてよい出力先(有線→USB→Bluetooth の順)。無ければ null */
    AudioDeviceInfo pick() {
        AudioDeviceInfo[] all = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        for (String want : new String[] { Outputs.WIRED, Outputs.USB, Outputs.BLUETOOTH }) {
            for (AudioDeviceInfo d : all) {
                if (want.equals(Outputs.kind(d.getType())) && allowed(d)) return d;
            }
        }
        return null;
    }

    /** 一度つながった出力先を覚える(外していても設定できるように) */
    void remember() {
        synchronized (lock) {
            SharedPreferences.Editor e = prefs.edit();
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                String kind = Outputs.kind(d.getType());
                if (kind == null) continue;
                String name = String.valueOf(d.getProductName()).trim();
                e.putString("known:" + Outputs.key(kind, name), kind + "\n" + name);
            }
            e.apply();
        }
    }

    List<Out> list() {
        synchronized (lock) {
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
    }
}
