package com.kaivoice.app;
import android.content.ContentProvider; import android.content.ContentValues; import android.database.Cursor; import android.net.Uri; import android.os.ParcelFileDescriptor;
import java.io.File; import java.io.FileNotFoundException;
/** 다운로드한 업데이트 APK를 설치 프로그램에 전달하는 최소 프로바이더 */
public class ApkProvider extends ContentProvider {
  public boolean onCreate(){return true;}
  public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
    File dir=new File(getContext().getCacheDir(),"updates");
    File f=new File(dir,new File(uri.getLastPathSegment()).getName());
    try{ if(!f.getCanonicalPath().startsWith(dir.getCanonicalPath())||!f.exists())throw new FileNotFoundException(); }catch(FileNotFoundException e){throw e;}catch(Exception e){throw new FileNotFoundException();}
    return ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
  }
  public String getType(Uri uri){return "application/vnd.android.package-archive";}
  public Cursor query(Uri u,String[] p,String s,String[] a,String o){return null;}
  public Uri insert(Uri u,ContentValues v){return null;}
  public int delete(Uri u,String s,String[] a){return 0;}
  public int update(Uri u,ContentValues v,String s,String[] a){return 0;}
}
