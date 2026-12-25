package com.gitwallaby.novelreader;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;

/** 部品: 他の音との関係(電話などが来たら lost を呼ぶ) */
final class Focus {
    private final AudioManager am;
    private final Runnable lost;
    private AudioFocusRequest request;

    Focus(AudioManager am, Runnable lost) {
        this.am = am;
        this.lost = lost;
    }

    boolean take() {
        request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(new AudioManager.OnAudioFocusChangeListener() {
                    @Override
                    public void onAudioFocusChange(int change) {
                        if (change < 0) lost.run();
                    }
                })
                .build();
        return am.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    void drop() {
        if (request != null) am.abandonAudioFocusRequest(request);
        request = null;
    }
}
