package com.kaivoice.app;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** 6.6 사진/화면 비전과 감성 필터용 이미지 처리. */
public final class VisionHelper {
    private VisionHelper() { }

    public static Bitmap decodeUri(Context context, Uri uri, int maxSide) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("사진을 열 수 없어요.");
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new Exception("사진 형식을 읽을 수 없어요.");
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSide);
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("사진을 열 수 없어요.");
            bitmap = BitmapFactory.decodeStream(in, null, opts);
        }
        if (bitmap == null) throw new Exception("사진을 읽을 수 없어요.");
        int rotation = 0;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in != null && Build.VERSION.SDK_INT >= 24) {
                ExifInterface exif = new ExifInterface(in);
                int orientation = exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                if (orientation == ExifInterface.ORIENTATION_ROTATE_90) rotation = 90;
                else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) rotation = 180;
                else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) rotation = 270;
            }
        } catch (Exception ignored) { }
        if (rotation != 0) {
            Matrix matrix = new Matrix();
            matrix.postRotate(rotation);
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0,
                    bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) bitmap.recycle();
            bitmap = rotated;
        }
        return scaleDown(bitmap, maxSide);
    }

    public static Bitmap decodeFile(File file, int maxSide) throws Exception {
        return decodeUriFile(file, maxSide);
    }

    private static Bitmap decodeUriFile(File file, int maxSide) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new Exception("촬영한 사진을 읽을 수 없어요.");
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSide);
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (bitmap == null) throw new Exception("촬영한 사진을 읽을 수 없어요.");
        int rotation = 0;
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90) rotation = 90;
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) rotation = 180;
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) rotation = 270;
        } catch (Exception ignored) { }
        if (rotation != 0) {
            Matrix matrix = new Matrix();
            matrix.postRotate(rotation);
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0,
                    bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) bitmap.recycle();
            bitmap = rotated;
        }
        return scaleDown(bitmap, maxSide);
    }

    private static int sampleSize(int width, int height, int maxSide) {
        int sample = 1;
        while (Math.max(width / (sample * 2), height / (sample * 2)) >= maxSide) {
            sample *= 2;
        }
        return sample;
    }

    public static Bitmap scaleDown(Bitmap bitmap, int maxSide) {
        int side = Math.max(bitmap.getWidth(), bitmap.getHeight());
        if (side <= maxSide) return bitmap;
        float ratio = (float) maxSide / side;
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                Math.max(1, Math.round(bitmap.getWidth() * ratio)),
                Math.max(1, Math.round(bitmap.getHeight() * ratio)), true);
        if (scaled != bitmap) bitmap.recycle();
        return scaled;
    }

    public static byte[] toJpeg(Bitmap bitmap, int quality) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out);
        return out.toByteArray();
    }

    /**
     * 따뜻한 감성 필터: 살짝 바랜 밝기, 따뜻한 색온도, 채도와 대비,
     * 부드러운 비네트를 한 번에 적용한다. 원본은 건드리지 않는다.
     */
    public static Bitmap applyWarmFilter(Bitmap source) {
        Bitmap result = Bitmap.createBitmap(source.getWidth(), source.getHeight(),
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        ColorMatrix saturation = new ColorMatrix();
        saturation.setSaturation(1.18f);

        float contrast = 1.08f;
        float translate = (-0.5f * contrast + 0.5f) * 255f + 8f;
        ColorMatrix contrastMatrix = new ColorMatrix(new float[] {
                contrast, 0, 0, 0, translate,
                0, contrast, 0, 0, translate,
                0, 0, contrast, 0, translate,
                0, 0, 0, 1, 0
        });

        // 따뜻한 톤: 빨강을 올리고 파랑을 낮춰 오후 햇살 같은 느낌
        ColorMatrix warm = new ColorMatrix(new float[] {
                1.12f, 0.03f, 0, 0, 10,
                0.01f, 1.03f, 0, 0, 4,
                0, 0.01f, 0.88f, 0, -6,
                0, 0, 0, 1, 0
        });

        ColorMatrix combined = new ColorMatrix();
        combined.postConcat(saturation);
        combined.postConcat(contrastMatrix);
        combined.postConcat(warm);
        paint.setColorFilter(new ColorMatrixColorFilter(combined));
        canvas.drawBitmap(source, 0, 0, paint);

        // 가장자리를 은은하게 어둡게 하는 비네트
        float cx = result.getWidth() / 2f;
        float cy = result.getHeight() / 2f;
        float radius = (float) Math.hypot(cx, cy);
        RadialGradient vignette = new RadialGradient(cx, cy, radius,
                new int[] {0x00000000, 0x00000000, 0x66000000},
                new float[] {0f, 0.58f, 1f}, Shader.TileMode.CLAMP);
        Paint vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        vignettePaint.setShader(vignette);
        canvas.drawRect(new RectF(0, 0, result.getWidth(), result.getHeight()), vignettePaint);
        return result;
    }

    /** 편집본을 갤러리 Pictures/KaiVoice에 저장하고 Uri를 돌려준다. */
    public static Uri saveToGallery(Context context, Bitmap bitmap, String fileName)
            throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            values.put(MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/KaiVoice");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
            Uri uri = context.getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new Exception("갤러리에 저장하지 못했어요.");
            try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                if (out == null || !bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                    throw new Exception("갤러리에 저장하지 못했어요.");
                }
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            context.getContentResolver().update(uri, values, null, null);
            return uri;
        }
        File dir = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "KaiVoice");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("저장 폴더를 만들지 못했어요.");
        File file = new File(dir, fileName);
        try (OutputStream out = new FileOutputStream(file)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                throw new Exception("사진을 저장하지 못했어요.");
            }
        }
        return Uri.fromFile(file);
    }

    /** 공유 시트에 넘길 임시 JPEG를 앱 캐시에 쓴다. */
    public static File writeShareFile(Context context, Bitmap bitmap, String fileName)
            throws Exception {
        File dir = new File(context.getCacheDir(), "vision");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("공유 파일을 만들지 못했어요.");
        File file = new File(dir, new File(fileName).getName());
        try (OutputStream out = new FileOutputStream(file)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                throw new Exception("공유 파일을 만들지 못했어요.");
            }
        }
        return file;
    }
}
