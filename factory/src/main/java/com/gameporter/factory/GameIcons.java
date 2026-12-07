package com.gameporter.factory;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/** Prepares the game icon and draws the adaptive-icon layers for the generated app. */
public final class GameIcons {

    public static final int SOURCE_SIZE = 512;

    private GameIcons() {}

    /** Loads any picture and center-crops it to a 512x512 square. */
    public static Bitmap loadSquare(ContentResolver resolver, Uri uri) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = resolver.openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0) throw new IOException("That file isn't a picture Android can read");
        int sample = 1;
        while (Math.min(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SOURCE_SIZE) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        Bitmap src;
        try (InputStream in = resolver.openInputStream(uri)) {
            src = BitmapFactory.decodeStream(in, null, opts);
        }
        if (src == null) throw new IOException("Couldn't decode the picture");
        int side = Math.min(src.getWidth(), src.getHeight());
        Rect crop = new Rect((src.getWidth() - side) / 2, (src.getHeight() - side) / 2,
                (src.getWidth() + side) / 2, (src.getHeight() + side) / 2);
        Bitmap out = Bitmap.createBitmap(SOURCE_SIZE, SOURCE_SIZE, Bitmap.Config.ARGB_8888);
        new Canvas(out).drawBitmap(src, crop, new Rect(0, 0, SOURCE_SIZE, SOURCE_SIZE), new Paint(Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    /** Default icon when none is picked: initials on a colour taken from the name. */
    public static Bitmap letterTile(String name) {
        Bitmap out = Bitmap.createBitmap(SOURCE_SIZE, SOURCE_SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        float[] hsv = {Math.abs(name.hashCode() % 360), 0.55f, 0.55f};
        c.drawColor(Color.HSVToColor(hsv));
        String initials = initials(name);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setTextSize(SOURCE_SIZE * (initials.length() > 1 ? 0.30f : 0.38f));
        p.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(initials, SOURCE_SIZE / 2f, SOURCE_SIZE / 2f - (fm.ascent + fm.descent) / 2, p);
        return out;
    }

    private static String initials(String name) {
        StringBuilder sb = new StringBuilder();
        for (String word : name.trim().split("[\\s:_\\-]+")) {
            if (!word.isEmpty() && sb.length() < 2) sb.appendCodePoint(word.codePointAt(0));
        }
        return sb.length() == 0 ? "?" : sb.toString().toUpperCase(Locale.ROOT);
    }

    /**
     * One adaptive-icon layer. Fill: the picture covers the whole 108dp layer (the launcher's
     * mask trims the edges). Fit: the picture sits inside the visible area on a matching colour.
     */
    public static byte[] renderLayer(Bitmap source, String role, int w, int h, boolean fit) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        if ("bg".equals(role)) {
            c.drawColor(fit ? edgeColour(source) : Color.BLACK);
        } else if (fit) {
            float inset = w * (18f / 108f); // visible area is the middle 72dp of 108dp
            c.drawBitmap(source, null, new RectF(inset, inset, w - inset, h - inset), paint);
        } else {
            c.drawBitmap(source, null, new RectF(0, 0, w, h), paint);
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        out.compress(Bitmap.CompressFormat.PNG, 100, o);
        return o.toByteArray();
    }

    /** Roughly what the launcher will show: the middle 72dp of the 108dp layers. */
    public static Bitmap preview(Bitmap source, boolean fit, int size) {
        int full = Math.round(size * 108f / 72f);
        Bitmap layers = Bitmap.createBitmap(full, full, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(layers);
        c.drawColor(fit ? edgeColour(source) : Color.BLACK);
        float inset = fit ? full * (18f / 108f) : 0f;
        c.drawBitmap(source, null, new RectF(inset, inset, full - inset, full - inset),
                new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        int off = (full - size) / 2;
        return Bitmap.createBitmap(layers, off, off, size, size);
    }

    private static int edgeColour(Bitmap b) {
        long r = 0, g = 0, bl = 0, n = 0;
        int s = b.getWidth();
        for (int i = 0; i < s; i += 8) {
            for (int px : new int[]{b.getPixel(i, 0), b.getPixel(i, s - 1), b.getPixel(0, i), b.getPixel(s - 1, i)}) {
                r += Color.red(px);
                g += Color.green(px);
                bl += Color.blue(px);
                n++;
            }
        }
        return Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
    }
}
