package com.gameporter.factory;

import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;

import java.io.File;

/** Converts between Android file locations and the Windows paths Wine sees. */
public final class StoragePaths {

    private StoragePaths() {}

    /**
     * Real file path for a file chosen in Android's file picker, or null if the picker
     * didn't reveal it (e.g. a cloud file or the "Recent" tab).
     */
    public static String fromPickerUri(Context context, Uri uri) {
        if (uri == null) return null;
        if ("file".equals(uri.getScheme())) return uri.getPath();
        try {
            if (!DocumentsContract.isDocumentUri(context, uri)) return null;
            String authority = uri.getAuthority();
            String id = DocumentsContract.getDocumentId(uri);
            if ("com.android.externalstorage.documents".equals(authority)) {
                int colon = id.indexOf(':');
                if (colon < 0) return null;
                String volume = id.substring(0, colon);
                String rel = id.substring(colon + 1);
                String root = "primary".equalsIgnoreCase(volume)
                        ? Environment.getExternalStorageDirectory().getAbsolutePath()
                        : "/storage/" + volume;
                return rel.isEmpty() ? root : root + "/" + rel;
            }
            if ("com.android.providers.downloads.documents".equals(authority) && id.startsWith("raw:")) {
                return id.substring(4);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static String downloadsRoot() {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getAbsolutePath();
    }

    /** Winlator Cmod's containers map the phone's Download folder to drive D: by default. */
    public static String toWindowsPath(String androidPath) {
        if (androidPath == null) return null;
        String p = normalise(androidPath.trim());
        String root = downloadsRoot();
        if (p.startsWith(root + "/")) {
            return "D:\\" + p.substring(root.length() + 1).replace('/', '\\');
        }
        return null;
    }

    private static String normalise(String p) {
        String primary = Environment.getExternalStorageDirectory().getAbsolutePath();
        for (String alias : new String[]{"/sdcard", "/storage/self/primary", "/mnt/sdcard"}) {
            if (p.equals(alias) || p.startsWith(alias + "/")) return primary + p.substring(alias.length());
        }
        return new File(p).getPath();
    }
}
