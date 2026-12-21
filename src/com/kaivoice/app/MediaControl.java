package com.kaivoice.app;
import android.content.Context; import android.media.AudioManager; import android.view.KeyEvent; import java.util.Locale;
/** 유튜브 PiP/음악 플레이어 재생 제어: 시스템 미디어 키 이벤트 전송 */
public class MediaControl {
  public static final int NONE=0, PLAY=1, PAUSE=2, NEXT=3, PREV=4, STOP=5, PIP=6;
  public static int parse(String text){
    String t=text.trim().toLowerCase(Locale.ROOT);
    boolean media=t.contains("음악")||t.contains("노래")||t.contains("유튜브")||t.contains("영상")||t.contains("비디오")||t.contains("music")||t.contains("song")||t.contains("youtube")||t.contains("video")||t.contains("曲")||t.contains("音楽");
    if(t.contains("pip")||t.contains("작은 화면")||t.contains("작은화면")||t.contains("화면 줄")||t.contains("picture in picture"))return PIP;
    if(t.contains("다음 곡")||t.contains("다음곡")||t.contains("다음 영상")||t.contains("next"))return NEXT;
    if(t.contains("이전 곡")||t.contains("이전곡")||t.contains("이전 영상")||t.contains("previous")||t.contains("prev"))return PREV;
    if(!media)return NONE;
    if(t.contains("멈춰")||t.contains("멈추")||t.contains("일시정지")||t.contains("정지")||t.contains("꺼")||t.contains("pause")||t.contains("stop")||t.contains("止め")||t.contains("一時停止"))return PAUSE;
    if(t.contains("재생")||t.contains("틀어")||t.contains("켜")||t.contains("play")||t.contains("resume")||t.contains("再生"))return PLAY;
    return NONE;
  }
  public static void send(Context c,int cmd){
    int code; switch(cmd){case PLAY:code=KeyEvent.KEYCODE_MEDIA_PLAY;break;case PAUSE:code=KeyEvent.KEYCODE_MEDIA_PAUSE;break;
      case NEXT:code=KeyEvent.KEYCODE_MEDIA_NEXT;break;case PREV:code=KeyEvent.KEYCODE_MEDIA_PREVIOUS;break;
      case STOP:code=KeyEvent.KEYCODE_MEDIA_STOP;break;default:return;}
    AudioManager am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
    am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,code));
    am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,code));
  }
}
