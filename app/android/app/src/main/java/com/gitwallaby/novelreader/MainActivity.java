package com.gitwallaby.novelreader;

import android.content.res.Configuration;
import android.graphics.Color;
import android.media.AudioManager;
import android.os.Bundle;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.core.content.ContextCompat;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(NvPlugin.class);
        // 最近使ったアプリの一覧に中身を映さない(最初の画面が出る前から)
        Shield.apply(this);
        super.onCreate(savedInstanceState);
        // 音量ボタンは、いつも音楽・読み上げの音量を動かす
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        look();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        look();
    }

    /** 端末の明るい・暗い配色に合わせる */
    private void look() {
        EdgeToEdge.enable(this, SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
                SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT));
        getBridge().getWebView().setBackgroundColor(ContextCompat.getColor(this, R.color.nr_bg));
    }
}
