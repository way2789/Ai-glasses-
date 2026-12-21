package com.way2789.aiglass.ai;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * v1.7: turn a camera / glasses photo URI into a compact base64 JPEG for Gemini inline_data.
 * Long side is downscaled to at most 1,024 px, JPEG quality 78, Base64.NO_WRAP.
 */
public final class ImageEncoder {

    public static final int MAX_SIDE_PX = 1024;
    public static final int JPEG_QUALITY = 78;

    private ImageEncoder() {
    }

    public static byte[] encodeUri(Context context, Uri uri) throws IOException {
        if (context == null || uri == null) throw new IOException("사진 URI가 없습니다.");
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("사진을 열 수 없습니다.");
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("사진 형식을 읽을 수 없습니다.");
        }

        BitmapFactory.Options decode = new BitmapFactory.Options();
        decode.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE_PX);
        decode.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap decoded;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("사진을 열 수 없습니다.");
            decoded = BitmapFactory.decodeStream(in, null, decode);
        }
        if (decoded == null) throw new IOException("사진 디코딩에 실패했습니다.");

        Bitmap scaled = scaleToMaxSide(decoded, MAX_SIDE_PX);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
            return out.toByteArray();
        } finally {
            if (scaled != decoded && !scaled.isRecycled()) scaled.recycle();
            if (!decoded.isRecycled()) decoded.recycle();
        }
    }

    public static String encodeUriToBase64(Context context, Uri uri) throws IOException {
        return toBase64(encodeUri(context, uri));
    }

    /** Raw photo bytes (e.g. an already-read glass JPEG) -> resized 1024px / JPEG 78% bytes. */
    public static byte[] encodeBytes(byte[] rawBytes) throws IOException {
        if (rawBytes == null || rawBytes.length == 0) throw new IOException("사진 데이터가 비어 있습니다.");
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("사진 형식을 읽을 수 없습니다.");
        }
        BitmapFactory.Options decode = new BitmapFactory.Options();
        decode.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE_PX);
        decode.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.length, decode);
        if (decoded == null) throw new IOException("사진 디코딩에 실패했습니다.");
        Bitmap scaled = scaleToMaxSide(decoded, MAX_SIDE_PX);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
            return out.toByteArray();
        } finally {
            if (scaled != decoded && !scaled.isRecycled()) scaled.recycle();
            if (!decoded.isRecycled()) decoded.recycle();
        }
    }

    public static String encodeBytesToBase64(byte[] rawBytes) throws IOException {
        return toBase64(encodeBytes(rawBytes));
    }

    public static Bitmap scaleToMaxSide(Bitmap source, int maxSide) {
        if (source == null) return null;
        int w = source.getWidth();
        int h = source.getHeight();
        int longSide = Math.max(w, h);
        if (longSide <= maxSide) return source;
        float ratio = (float) maxSide / (float) longSide;
        int nw = Math.max(1, Math.round(w * ratio));
        int nh = Math.max(1, Math.round(h * ratio));
        return Bitmap.createScaledBitmap(source, nw, nh, true);
    }

    public static int calculateInSampleSize(int width, int height, int maxSide) {
        int sample = 1;
        int longSide = Math.max(width, height);
        while (longSide / (sample * 2) >= maxSide) {
            sample *= 2;
        }
        return Math.max(1, sample);
    }

    public static String toBase64(byte[] jpegBytes) {
        if (jpegBytes == null) return "";
        return Base64.encodeToString(jpegBytes, Base64.NO_WRAP);
    }
}
