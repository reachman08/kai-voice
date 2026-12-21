package com.kaivoice.app;
import android.content.Context; import android.media.AudioManager; import android.view.KeyEvent; import java.util.Locale;
/** 유튜브 PiP/음악 플레이어 재생 제어: 시스템 미디어 키 이벤트 전송 */
public class MediaControl {
  public static final int NONE=0, PLAY=1, PAUSE=2, NEXT=3, PREV=4, STOP=5, PIP=6;
  public static int parse(String text){
    if(text==null)return NONE;
    String t=text.trim().toLowerCase(Locale.ROOT);
    String compact=t.replaceAll("[\\s\\p{Punct}]+","");
    boolean media=t.contains("음악")||t.contains("노래")||t.contains("유튜브")||t.contains("영상")||t.contains("비디오")||t.contains("music")||t.contains("song")||t.contains("youtube")||t.contains("video")||t.contains("曲")||t.contains("音楽");
    if(t.contains("pip")||compact.contains("작은화면")||t.contains("화면 줄")||t.contains("picture in picture"))return PIP;
    // 6.4: 짧은 미디어 명령은 "유튜브/영상" 같은 단어가 없어도 즉시 실행한다.
    // 영상 재생 중 "일시정지"만 열 번 말해도 media 단어가 없다는 이유로
    // 로컬 명령이 되지 않던 문제를 고친다.
    if(compact.contains("다음곡")||compact.contains("다음영상")||compact.equals("다음")||compact.equals("다음으로")||compact.equals("다음거")||t.contains("next"))return NEXT;
    if(compact.contains("이전곡")||compact.contains("이전영상")||compact.equals("이전")||compact.equals("이전으로")||compact.equals("이전거")||t.contains("previous")||t.contains("prev"))return PREV;
    if(compact.contains("일시정지")||compact.contains("멈춰")||compact.contains("멈추")||compact.contains("정지해")||compact.equals("정지")||t.contains("pause")||compact.equals("stop")||t.contains("止め")||t.contains("一時停止")||t.contains("暂停"))return PAUSE;
    if(media&&(compact.contains("꺼")||t.contains("stop")))return PAUSE;
    if(compact.contains("재생해")||compact.equals("재생")||compact.contains("틀어")||t.contains("play")||t.contains("resume")||t.contains("再生")||t.contains("播放"))return PLAY;
    if(media&&compact.contains("켜"))return PLAY;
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
