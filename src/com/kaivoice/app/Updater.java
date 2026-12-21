package com.kaivoice.app;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import org.json.JSONArray; import org.json.JSONObject;
import java.io.*; import java.net.*; import java.nio.charset.StandardCharsets;
/** GitHub Releases 자동 업데이트 */
public class Updater {
  public interface Callback { void onResult(String msg, String version, String apkUrl); }
  public static String currentVersion(Context c){ try{return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName;}catch(Exception e){return "0";} }
  static int[] parse(String v){ v=v.trim().replaceFirst("^[vV]","").split("[-+]")[0]; String[] p=v.split("\\."); int[] r=new int[Math.max(3,p.length)]; for(int i=0;i<p.length;i++){try{r[i]=Integer.parseInt(p[i].replaceAll("[^0-9]",""));}catch(Exception e){r[i]=0;}} return r; }
  static boolean isNewer(String latest,String current){int[] a=parse(latest),b=parse(current);int n=Math.max(a.length,b.length);for(int i=0;i<n;i++){int x=i<a.length?a[i]:0,y=i<b.length?b[i]:0;if(x!=y)return x>y;}return false;}
  public static void check(Context ctx,String repo,Callback cb){
    new Thread(()->{ try{
      String clean=repo.trim().replace("https://github.com/","").replaceAll("/$","");
      if(!clean.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")){cb.onResult("GitHub 저장소는 owner/repo 형식으로 입력해 주세요.",null,null);return;}
      HttpURLConnection c=(HttpURLConnection)new URL("https://api.github.com/repos/"+clean+"/releases/latest").openConnection();
      c.setConnectTimeout(15000);c.setReadTimeout(20000);c.setRequestProperty("Accept","application/vnd.github+json");c.setRequestProperty("User-Agent","KaiVoice-Android");
      int code=c.getResponseCode(); InputStream in=code>=200&&code<300?c.getInputStream():c.getErrorStream();
      String body=read(in);
      if(code==404){cb.onResult("GitHub 저장소나 릴리스를 찾지 못했어요. owner/repo와 릴리스가 있는지 확인해 주세요.",null,null);return;}
      if(code<200||code>=300){cb.onResult("업데이트 확인 실패 (오류 "+code+")",null,null);return;}
      JSONObject o=new JSONObject(body); String tag=o.optString("tag_name",""); String url=null;
      JSONArray assets=o.optJSONArray("assets");
      if(assets!=null) for(int i=0;i<assets.length();i++){JSONObject a=assets.getJSONObject(i); if(a.optString("name").toLowerCase().endsWith(".apk")){url=a.optString("browser_download_url");break;}}
      String cur=currentVersion(ctx);
      if(!isNewer(tag,cur)) cb.onResult("최신 버전이에요. (현재 "+cur+")",tag,null);
      else if(url==null) cb.onResult("새 버전 "+tag+"가 있지만 릴리스에 APK 파일이 없어요.",tag,null);
      else cb.onResult("새 버전 "+tag+"가 있어요. (현재 "+cur+")",tag,url);
    }catch(Exception e){cb.onResult("업데이트 확인 실패: 인터넷과 저장소 이름을 확인해 주세요.",null,null);} }).start();
  }
  private static String read(InputStream in)throws Exception{ if(in==null)return ""; BufferedReader r=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8)); StringBuilder s=new StringBuilder();String l;while((l=r.readLine())!=null)s.append(l);r.close();return s.toString(); }
  public static void downloadAndInstall(Context ctx,String apkUrl,String version,Callback cb){
    if(Build.VERSION.SDK_INT>=26 && !ctx.getPackageManager().canRequestPackageInstalls()){
      cb.onResult("설치하려면 '이 앱에서 설치 허용'을 켜주세요. 설정 화면을 열게요.",version,apkUrl);
      Intent i=new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+ctx.getPackageName())); i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i); return;
    }
    new Thread(()->{ try{
      File dir=new File(ctx.getCacheDir(),"updates"); if(!dir.exists())dir.mkdirs();
      File out=new File(dir,"kaivoice-"+version.replaceAll("[^A-Za-z0-9_.-]","")+".apk");
      HttpURLConnection c=(HttpURLConnection)new URL(apkUrl).openConnection(); c.setInstanceFollowRedirects(true); c.setConnectTimeout(20000);c.setReadTimeout(60000);c.setRequestProperty("User-Agent","KaiVoice-Android");
      if(c.getResponseCode()<200||c.getResponseCode()>=300)throw new IOException("HTTP "+c.getResponseCode());
      try(InputStream in=c.getInputStream();OutputStream os=new FileOutputStream(out)){byte[] b=new byte[8192];int n;while((n=in.read(b))>0)os.write(b,0,n);}
      Uri uri=Uri.parse("content://com.kaivoice.app.apkprovider/"+out.getName());
      Intent i=new Intent(Intent.ACTION_VIEW); i.setDataAndType(uri,"application/vnd.android.package-archive");
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_GRANT_READ_URI_PERMISSION);
      ctx.startActivity(i); cb.onResult("다운로드 완료. 설치 화면에서 '설치'를 눌러주세요.",version,apkUrl);
    }catch(Exception e){cb.onResult("다운로드 실패: "+e.getMessage(),version,apkUrl);} }).start();
  }
}
