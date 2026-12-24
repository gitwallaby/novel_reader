package com.gitwallaby.novelreader;

import android.graphics.Color;
import android.media.AudioManager;
import android.os.Bundle;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(NvPlugin.class);
        super.onCreate(savedInstanceState);
        // 音量ボタンは、いつも音楽・読み上げの音量を動かす
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        EdgeToEdge.enable(this, SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT));
    }
}
