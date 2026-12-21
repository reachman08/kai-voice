package com.kaivoice.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 업데이트 APK와 카메라/공유용 임시 사진을 다른 앱에 전달하는 최소 프로바이더.
 * 캐시 아래 updates/와 vision/ 폴더의 파일만 열고, 경로 탈출은 막는다.
 */
public class ApkProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    private File resolve(Uri uri) throws FileNotFoundException {
        try {
            String segment = uri.getLastPathSegment();
            if (segment == null) throw new FileNotFoundException();
            String name = new File(segment).getName();
            String path = uri.getPath() == null ? "" : uri.getPath();
            String folder = path.contains("/vision/") ? "vision" : "updates";
            File dir = new File(getContext().getCacheDir(), folder);
            File file = new File(dir, name);
            if (!file.getCanonicalPath().startsWith(dir.getCanonicalPath())
                    || !file.exists()) {
                throw new FileNotFoundException();
            }
            return file;
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Exception e) {
            throw new FileNotFoundException();
        }
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        int flags = ParcelFileDescriptor.MODE_READ_ONLY;
        if (mode != null && mode.contains("w")) {
            flags = ParcelFileDescriptor.MODE_READ_WRITE
                    | ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE;
        }
        return ParcelFileDescriptor.open(resolveForWrite(uri), flags);
    }

    private File resolveForWrite(Uri uri) throws FileNotFoundException {
        // 카메라 앱이 촬영 결과를 쓸 수 있게 vision 폴더 파일은 없어도 만든다.
        try {
            String path = uri.getPath() == null ? "" : uri.getPath();
            if (!path.contains("/vision/")) return resolve(uri);
            String segment = uri.getLastPathSegment();
            if (segment == null) throw new FileNotFoundException();
            File dir = new File(getContext().getCacheDir(), "vision");
            if (!dir.exists() && !dir.mkdirs()) throw new FileNotFoundException();
            File file = new File(dir, new File(segment).getName());
            if (!file.getCanonicalPath().startsWith(dir.getCanonicalPath())) {
                throw new FileNotFoundException();
            }
            return file;
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Exception e) {
            throw new FileNotFoundException();
        }
    }

    @Override public String getType(Uri uri) {
        String name = uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment();
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".png")) return "image/png";
        return "application/vnd.android.package-archive";
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
