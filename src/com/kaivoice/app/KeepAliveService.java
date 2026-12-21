package com.kaivoice.app;
import android.app.*; import android.content.*; import android.content.pm.ServiceInfo; import android.os.*;
/** 화면이 꺼져도 청취 프로세스를 유지하는 포그라운드 서비스(마이크 타입)+웨이크락 */
public class KeepAliveService extends Service {
  private PowerManager.WakeLock lock;
  public IBinder onBind(Intent i){return null;}
  public void onCreate(){super.onCreate();
    NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
    if(Build.VERSION.SDK_INT>=26) nm.createNotificationChannel(new NotificationChannel("kaivoice_listen","KaiVoice 듣기",NotificationManager.IMPORTANCE_LOW));
    Intent open=new Intent(this,MainActivity.class); PendingIntent pi=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    Notification n=new Notification.Builder(this,"kaivoice_listen").setSmallIcon(android.R.drawable.ic_btn_speak_now)
      .setContentTitle("KaiVoice 듣는 중").setContentText("화면이 꺼져 있어도 음성 명령을 기다려요. 배터리를 더 쓸 수 있어요.")
      .setContentIntent(pi).setOngoing(true).build();
    if(Build.VERSION.SDK_INT>=29) startForeground(41,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE); else startForeground(41,n);
    PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
    lock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"KaiVoice:Listening"); lock.setReferenceCounted(false); lock.acquire();
  }
  public int onStartCommand(Intent i,int f,int id){return START_STICKY;}
  public void onDestroy(){ if(lock!=null&&lock.isHeld())lock.release(); super.onDestroy(); }
  public static void start(Context c){ Intent i=new Intent(c,KeepAliveService.class); if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i); else c.startService(i); }
  public static void stop(Context c){ c.stopService(new Intent(c,KeepAliveService.class)); }
}
