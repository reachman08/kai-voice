package com.kaivoice.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * 듣는 동안 프로세스를 유지하는 포그라운드 서비스 (microphone 타입).
 *
 * 5.4: startForeground 실패(마이크 권한 없음, 배경 시작 제한 등)가 앱을
 * 죽이지 않게 감싸고, 웨이크락은 무기한이 아니라 시간 제한을 둔다.
 * 듣기를 멈추면 MainActivity가 이 서비스를 멈춘다.
 */
public class KeepAliveService extends Service {

    private PowerManager.WakeLock lock;
    private static final long WAKELOCK_MS = 15 * 60 * 1000L;

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        DiagLog.init(this);
        try {
            NotificationManager nm =
                    (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && nm != null) {
                nm.createNotificationChannel(new NotificationChannel(
                        "kaivoice_listen", "KaiVoice 듣기",
                        NotificationManager.IMPORTANCE_LOW));
            }
            Intent open = new Intent(this, MainActivity.class);
            PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(this, "kaivoice_listen")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .setContentTitle("KaiVoice 듣는 중")
                    .setContentText("음성 명령을 기다려요. 팝업을 누르면 멈춰요.")
                    .setContentIntent(pi)
                    .setOngoing(true)
                    .build();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(41, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(41, n);
            }
            DiagLog.log("fgs", "포그라운드 서비스 시작 (microphone)");
        } catch (Exception e) {
            DiagLog.log("fgs", "시작 실패: " + e);
            stopSelf();
            return;
        }
        acquireWakeLock();
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm == null) return;
            if (lock == null) {
                lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KaiVoice:Listening");
                lock.setReferenceCounted(false);
            }
            lock.acquire(WAKELOCK_MS);
        } catch (Exception e) {
            DiagLog.log("fgs", "웨이크락 실패: " + e.getMessage());
        }
    }

    @Override
    public int onStartCommand(Intent i, int f, int id) {
        acquireWakeLock();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        DiagLog.log("fgs", "포그라운드 서비스 종료");
        try {
            if (lock != null && lock.isHeld()) lock.release();
        } catch (Exception ignored) { }
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Exception ignored) { }
        super.onDestroy();
    }

    public static void start(Context c) {
        Intent i = new Intent(c, KeepAliveService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    public static void stop(Context c) {
        try { c.stopService(new Intent(c, KeepAliveService.class)); }
        catch (Exception ignored) { }
    }
}
