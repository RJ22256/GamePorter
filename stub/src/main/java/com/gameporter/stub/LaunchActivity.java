package com.gameporter.stub;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/**
 * The only screen of a generated game app. It has no UI of its own: it hands the
 * game over to the Wine engine (Winlator Cmod) and closes.
 *
 * Cmod launches games from a ".desktop" shortcut file, the same way front-ends such as
 * ES-DE and Pegasus do. This activity writes that file into Download/GamePorter/ (via
 * MediaStore, so no storage permission is needed) and starts Cmod's game screen with it.
 */
public class LaunchActivity extends Activity {

    private static final String PREFS = "gameporter";
    private static final String KEY_DESKTOP_URI = "desktopUri";
    private static final String FACTORY_PACKAGE = "com.gameporter.factory";

    private JSONObject config;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            config = loadConfig(this);
        } catch (Exception e) {
            showMessage("This game app is damaged", "Its settings file couldn't be read. Rebuild it in GamePorter.\n\n" + e);
            return;
        }

        String enginePackage = config.optString("enginePackage", "com.winlator.cmod");
        if (!isInstalled(enginePackage)) {
            showEngineMissing(enginePackage);
            return;
        }

        String shortcutPath;
        try {
            shortcutPath = writeShortcutFile();
        } catch (Exception e) {
            showMessage("Couldn't prepare the game", "Writing the launch file to Download/GamePorter failed.\n\n" + e);
            return;
        }

        Intent intent = new Intent();
        intent.setClassName(enginePackage,
                config.optString("engineActivity", "com.winlator.cmod.XServerDisplayActivity"));
        intent.putExtra("container_id", config.optInt("containerId", 1));
        intent.putExtra("shortcut_path", shortcutPath);
        intent.putExtra("shortcut_name", config.optString("name"));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        try {
            startActivity(intent);
            finish();
        } catch (ActivityNotFoundException | SecurityException e) {
            showMessage("Couldn't open the engine",
                    "The engine app is installed but refused the launch. Check the engine settings in GamePorter.\n\n" + e);
        }
    }

    // ---------------------------------------------------------------- config

    static JSONObject loadConfig(Context context) throws Exception {
        try (InputStream in = context.getAssets().open("game.json")) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
            return new JSONObject(buf.toString(StandardCharsets.UTF_8.name()));
        }
    }

    private boolean isInstalled(String packageName) {
        try {
            getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- .desktop file

    /** Builds the shortcut in the exact format Winlator Cmod's own shortcuts use. */
    String buildDesktopEntry() {
        String name = config.optString("name", "Game");
        String winPath = config.optString("windowsExePath");
        // Cmod un-escapes the Exec path, turning each "\\\\" back into one "\".
        String escaped = winPath.replace("\\", "\\\\\\\\");
        String exeName = winPath.substring(winPath.lastIndexOf('\\') + 1);

        StringBuilder sb = new StringBuilder();
        sb.append("[Desktop Entry]\n");
        sb.append("Name=").append(name).append('\n');
        sb.append("Exec=env WINEPREFIX=\"/home/xuser/.wine\" wine ").append(escaped).append('\n');
        sb.append("Type=Application\n");
        sb.append("StartupNotify=true\n");
        sb.append("Icon=\n");
        sb.append("StartupWMClass=").append(exeName).append('\n');
        sb.append('\n');
        sb.append("[Extra Data]\n");
        sb.append("container_id=").append(config.optInt("containerId", 1)).append('\n');
        JSONObject extras = config.optJSONObject("extras");
        if (extras != null) {
            for (Iterator<String> it = extras.keys(); it.hasNext(); ) {
                String key = it.next();
                String value = extras.optString(key).replace('\n', ' ').trim();
                if (!value.isEmpty()) sb.append(key).append('=').append(value).append('\n');
            }
        }
        return sb.toString();
    }

    /**
     * Writes Download/GamePorter/&lt;name&gt;.desktop and returns its real file path,
     * which is what Cmod expects. The file is rewritten on every launch so changes
     * made by rebuilding the app always apply.
     */
    private String writeShortcutFile() throws IOException {
        ContentResolver resolver = getContentResolver();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        byte[] data = buildDesktopEntry().getBytes(StandardCharsets.UTF_8);

        String saved = prefs.getString(KEY_DESKTOP_URI, null);
        if (saved != null) {
            Uri uri = Uri.parse(saved);
            try (OutputStream out = resolver.openOutputStream(uri, "wt")) {
                if (out != null) {
                    out.write(data);
                    out.flush();
                    String path = realPath(resolver, uri);
                    if (path != null) return path;
                }
            } catch (Exception ignored) {
                // Deleted or no longer ours: make a new one below.
            }
        }

        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, safeFileName(config.optString("name", "game")) + ".desktop");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/GamePorter/");
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Android refused to create the file");
        try (OutputStream out = resolver.openOutputStream(uri, "wt")) {
            if (out == null) throw new IOException("Couldn't open the new file");
            out.write(data);
            out.flush();
        }
        prefs.edit().putString(KEY_DESKTOP_URI, uri.toString()).apply();
        String path = realPath(resolver, uri);
        if (path == null) throw new IOException("Couldn't find where Android saved the file");
        return path;
    }

    @SuppressWarnings("deprecation")
    private static String realPath(ContentResolver resolver, Uri uri) {
        String[] cols = {MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATA};
        try (Cursor c = resolver.query(uri, cols, null, null, null)) {
            if (c == null || !c.moveToFirst()) return null;
            String rel = c.getString(0);
            String name = c.getString(1);
            if (rel != null && name != null) {
                String root = Environment.getExternalStorageDirectory().getAbsolutePath();
                return root + "/" + (rel.endsWith("/") ? rel : rel + "/") + name;
            }
            String data = c.getString(2);
            return (data != null && !data.isEmpty()) ? data : null;
        } catch (Exception e) {
            return null;
        }
    }

    static String safeFileName(String s) {
        String cleaned = s.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1F]", "").trim();
        return cleaned.isEmpty() ? "game" : cleaned;
    }

    // ---------------------------------------------------------------- messages

    private void showEngineMissing(String enginePackage) {
        boolean factoryInstalled = isInstalled(FACTORY_PACKAGE);
        AlertDialog.Builder b = dialog()
                .setTitle(config.optString("name", "This game") + " needs its engine")
                .setMessage("Games run through Winlator Cmod (" + enginePackage + "), which isn't installed.\n\n"
                        + "Open GamePorter and tap \"Download & install\" in the Engine section, "
                        + "then open Winlator Cmod once to finish its setup.")
                .setNegativeButton("Close", (d, w) -> finish());
        if (factoryInstalled) {
            b.setPositiveButton("Open GamePorter", (d, w) -> {
                Intent i = getPackageManager().getLaunchIntentForPackage(FACTORY_PACKAGE);
                if (i != null) startActivity(i);
                finish();
            });
        }
        b.show();
    }

    private void showMessage(String title, String message) {
        dialog().setTitle(title).setMessage(message).setPositiveButton("OK", (d, w) -> finish()).show();
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setOnCancelListener(d -> finish());
    }
}
