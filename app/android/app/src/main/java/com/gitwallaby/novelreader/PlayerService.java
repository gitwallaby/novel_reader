package com.gitwallaby.novelreader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;

/**
 * 画面を消しても読み上げを続けるための前景サービス。通知欄とイヤホンのボタンから、
 * 前のページ・再生/一時停止・次のページ。出す文は Caption が決める(作品名と話の名前は『作品名を表示』がオンの間だけ。『文字を隠す』の間は出さない)。
 * ロック画面では『非公開』にして、端末が中身を隠すときは、どの作品か分からない控えの通知を出す。
 */
public class PlayerService extends Service implements Player.Listener {
    private static final String CH = "nv_play";
    private static final int NID = 5201;
    private static final String A_PLAY = "nv.PLAY";
    private static final String A_PAUSE = "nv.PAUSE";
    private static final String A_NEXT = "nv.NEXT";
    private static final String A_PREV = "nv.PREV";

    private Player player;
    private MediaSession session;

    static void start(Context c) {
        c.startForegroundService(new Intent(c, PlayerService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        player = Player.get(this);
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CH, "読み上げ", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        session = new MediaSession(this, "novelreader");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                player.play();
            }

            @Override
            public void onPause() {
                player.pause();
            }

            @Override
            public void onStop() {
                player.pause();
            }

            @Override
            public void onSkipToNext() {
                player.nextPage();
            }

            @Override
            public void onSkipToPrevious() {
                player.prevPage();
            }
        });
        session.setActive(true);
        player.addListener(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        show(true);
        String a = intent == null ? null : intent.getAction();
        if (A_PLAY.equals(a)) player.play();
        else if (A_PAUSE.equals(a)) player.pause();
        else if (A_NEXT.equals(a)) player.nextPage();
        else if (A_PREV.equals(a)) player.prevPage();
        return START_NOT_STICKY;
    }

    @Override
    public void onState() {
        show(false);
    }

    @Override
    public void onOutputs() {}

    private PendingIntent action(String a, int req) {
        Intent i = new Intent(this, PlayerService.class).setAction(a);
        return PendingIntent.getService(this, req, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification.Action button(int icon, String label, String a, int req) {
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), label, action(a, req)).build();
    }

    /** 通知1枚分。ボタンは、どちらの通知にも同じものを付ける */
    private Notification.Builder card(Caption c, boolean playing) {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_stat_nr)
                .setContentTitle(c.title)
                .setContentText(c.text)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(playing)
                .setOnlyAlertOnce(true)
                .addAction(button(android.R.drawable.ic_media_previous, "前のページ", A_PREV, 1))
                .addAction(playing
                        ? button(android.R.drawable.ic_media_pause, "一時停止", A_PAUSE, 2)
                        : button(android.R.drawable.ic_media_play, "再生", A_PLAY, 3))
                .addAction(button(android.R.drawable.ic_media_next, "次のページ", A_NEXT, 4))
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2));
    }

    private void show(boolean enter) {
        Book b = player.book();
        boolean playing = player.playing();
        Caption c = Caption.of(playing, !player.hidden && player.titles, b);
        long acts = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(acts)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN, playing ? 1f : 0f)
                .build());
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, c.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, c.text)
                .build());

        Notification n = card(c, playing)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(card(Caption.plain(playing), playing)
                        .setVisibility(Notification.VISIBILITY_PUBLIC)
                        .build())
                .build();
        if (enter) {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(NID, n);
        } else {
            ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID, n);
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        player.pause();
        stopForeground(true);
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        player.removeListener(this);
        session.release();
        ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NID);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
