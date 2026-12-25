package com.wchung.qrshare;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Persisted appearance of the generated symbol: colours and an optional centre logo. */
public final class QrStyle {

    private static final String PREFS = "qrshare";
    private static final String KEY_FG = "fg";
    private static final String KEY_BG = "bg";
    private static final String KEY_ECC = "ecc";
    private static final String LOGO_NAME = "qr_logo.png";
    private static final int MAX_LOGO_INPUT_BYTES = 16 * 1024 * 1024;
    private static final int MAX_LOGO_DECODE_DIM = 512;
    private static final int LOGO_SIZE = 256;

    public static final int DEFAULT_FG = Color.BLACK;
    public static final int DEFAULT_BG = Color.WHITE;

    private static Bitmap cachedLogo;
    private static long cachedMod = -1L;
    private static long cachedLen = -1L;

    private QrStyle() {
    }

    private static android.content.SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int foreground(Context context) {
        return prefs(context).getInt(KEY_FG, DEFAULT_FG);
    }

    public static int background(Context context) {
        return prefs(context).getInt(KEY_BG, DEFAULT_BG);
    }

    public static int ecc(Context context) {
        return QrCapacity.clamp(prefs(context).getInt(KEY_ECC, QrCapacity.DEFAULT_ECC));
    }

    public static void setEcc(Context context, int eccIndex) {
        prefs(context).edit().putInt(KEY_ECC, QrCapacity.clamp(eccIndex)).apply();
    }

    public static void setColors(Context context, int foreground, int background) {
        prefs(context).edit().putInt(KEY_FG, foreground).putInt(KEY_BG, background).apply();
    }

    private static File logoFile(Context context) {
        return new File(context.getFilesDir(), LOGO_NAME);
    }

    public static boolean hasLogo(Context context) {
        return logoFile(context).exists();
    }

    /** Decodes a picked image once (downsampled to prevent OOM) and stores it as a small PNG. */
    public static synchronized void setLogo(Context context, Uri uri) throws IOException {
        byte[] bytes = QrEngine.readBoundedBytes(context, uri, MAX_LOGO_INPUT_BYTES);
        Bitmap bitmap = QrEngine.decodeSampled(bytes, MAX_LOGO_DECODE_DIM);
        if (bitmap == null) {
            throw new IOException("Cannot decode the picked image");
        }
        Bitmap square = null;
        Bitmap small = null;
        File target = logoFile(context);
        File temp = new File(context.getFilesDir(), LOGO_NAME + ".tmp");
        try {
            int side = Math.min(bitmap.getWidth(), bitmap.getHeight());
            int left = (bitmap.getWidth() - side) / 2;
            int top = (bitmap.getHeight() - side) / 2;
            square = Bitmap.createBitmap(bitmap, left, top, side, side);
            small = Bitmap.createScaledBitmap(square, LOGO_SIZE, LOGO_SIZE, true);

            FileOutputStream out = new FileOutputStream(temp);
            try {
                if (!small.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw new IOException("Cannot compress logo image");
                }
            } finally {
                out.close();
            }
            if (!temp.renameTo(target)) {
                if (target.exists() && !target.delete()) {
                    throw new IOException("Cannot replace existing logo");
                }
                if (!temp.renameTo(target)) {
                    throw new IOException("Cannot commit logo image");
                }
            }
            cachedLogo = small;
            cachedMod = target.lastModified();
            cachedLen = target.length();
            small = null; // owned by cache now
        } finally {
            if (small != null && small != square && small != bitmap) {
                small.recycle();
            }
            if (square != null && square != bitmap && square != cachedLogo) {
                square.recycle();
            }
            if (bitmap != cachedLogo) {
                bitmap.recycle();
            }
            if (temp.exists() && !temp.delete()) {
                // Best effort cleanup.
            }
        }
    }

    /** Returns the cached centre logo bitmap, or null if none is set. Do not recycle. */
    public static synchronized Bitmap logo(Context context) {
        File file = logoFile(context);
        if (!file.exists()) {
            cachedLogo = null;
            cachedMod = -1L;
            cachedLen = -1L;
            return null;
        }
        long mod = file.lastModified();
        long len = file.length();
        if (cachedLogo != null && !cachedLogo.isRecycled() && mod == cachedMod && len == cachedLen) {
            return cachedLogo;
        }
        cachedLogo = BitmapFactory.decodeFile(file.getAbsolutePath());
        cachedMod = mod;
        cachedLen = len;
        return cachedLogo;
    }

    public static synchronized void clearLogo(Context context) {
        cachedLogo = null;
        cachedMod = -1L;
        cachedLen = -1L;
        File file = logoFile(context);
        if (file.exists() && !file.delete()) {
            // Best effort; the next setLogo overwrites it anyway.
        }
    }
}
