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
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/**
 * The only screen of a generated game app. It hands the game over to the Wine engine
 * (Winlator Mali or Cmod, both Winlator forks) and stays invisibly behind it.
 *
 * Cmod launches games from a ".desktop" shortcut file, the same way front-ends such as
 * ES-DE and Pegasus do. This activity writes that file into Download/GamePorter/ (via
 * MediaStore, so no storage permission is needed) and starts Cmod's game screen with it.
 *
 * Cmod quits silently when the container number doesn't exist or it can't read the
 * shortcut file. If Cmod comes back to us within a few seconds, we show what to fix.
 */
public class LaunchActivity extends Activity {

    private static final String PREFS = "gameporter";
    private static final String KEY_DESKTOP_URI = "desktopUri";
    private static final String KEY_CONTAINER = "containerOverride";
    private static final String FACTORY_PACKAGE = "com.gameporter.factory";
    /** Wine takes longer than this to start a game, so a quicker return means Cmod gave up. */
    private static final long QUICK_EXIT_MS = 8000;

    private JSONObject config;
    private long launchedAt;            // SystemClock.elapsedRealtime() of the last hand-off, 0 = none
    private boolean bringBackRequested;  // icon tapped again while the game may still be running
    private boolean dialogOpen;
    private String lastShortcutPath = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) launchedAt = savedInstanceState.getLong("launchedAt");
        try {
            config = loadConfig(this);
        } catch (Exception e) {
            showMessage("This game app is damaged", "Its settings file couldn't be read. Rebuild it in GamePorter.\n\n" + e);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong("launchedAt", launchedAt);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        bringBackRequested = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (config == null || dialogOpen) return;
        if (launchedAt == 0) {
            startGame(false);
        } else if (bringBackRequested) {
            bringBackRequested = false;
            startGame(true); // back to the running game instead of restarting it
        } else if (SystemClock.elapsedRealtime() - launchedAt < QUICK_EXIT_MS) {
            showQuickExitHelp();
        } else {
            finish(); // the game ended normally
        }
    }

    // ---------------------------------------------------------------- launching

    private void startGame(boolean bringBack) {
        String enginePackage = enginePackage();
        if (!isInstalled(enginePackage)) {
            showEngineMissing(enginePackage);
            return;
        }
        try {
            lastShortcutPath = writeShortcutFile();
        } catch (Exception e) {
            showMessage("Couldn't prepare the game", "Writing the launch file to Download/GamePorter failed.\n\n" + e);
            return;
        }

        Intent intent = new Intent();
        intent.setClassName(enginePackage,
                config.optString("engineActivity", "com.winlator.cmod.XServerDisplayActivity"));
        intent.putExtra("container_id", containerId());
        intent.putExtra("shortcut_path", lastShortcutPath);
        intent.putExtra("shortcut_name", config.optString("name"));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | (bringBack ? 0 : Intent.FLAG_ACTIVITY_CLEAR_TASK));
        try {
            launchedAt = SystemClock.elapsedRealtime();
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            launchedAt = 0;
            showMessage("Couldn't open the engine",
                    "The engine app is installed but refused the launch. Check the engine settings in GamePorter.\n\n" + e);
        }
    }

    private String engineName() {
        return config.optString("engineName", "the engine");
    }

    private String enginePackage() {
        return config.optString("enginePackage", "com.winlator.cmod");
    }

    private int containerId() {
        int fromBuild = config.optInt("containerId", 1);
        return getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_CONTAINER, fromBuild);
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
        sb.append("container_id=").append(containerId()).append('\n');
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

    // ---------------------------------------------------------------- help when Cmod quits

    private void showQuickExitHelp() {
        String engine = enginePackage();
        int container = containerId();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);

        TextView text = new TextView(this);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setText(engineName() + " opened and closed again. It does that without a message when:\n\n"
                + "1. It has no container number " + container + ". Open it, check the number of the container "
                + "you play in (new containers are named like \"Container-1\"), and set it here.\n\n"
                + "2. It can't read your Download folder. Give it \"All files access\".\n\n"
                + "3. It hasn't finished its first-time setup. Open it once and wait for its main screen.\n\n"
                + "Launch file: " + lastShortcutPath);
        box.addView(text);

        AlertDialog d = dialog()
                .setTitle(config.optString("name", "The game") + " closed straight away")
                .setView(wrapScroll(box))
                .setPositiveButton("Try again", (x, w) -> {
                    dialogOpen = false;
                    startGame(false);
                })
                .setNegativeButton("Close", (x, w) -> finish())
                .create();

        box.addView(actionButton("Allow it all files access", v -> openAllFilesAccess(engine)));
        box.addView(actionButton("Change container number (now " + container + ")", v -> {
            d.dismiss();
            askContainerNumber();
        }));
        box.addView(actionButton("Open " + engineName(), v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage(engine);
            if (i != null) startActivity(i);
        }));
        dialogOpen = true;
        d.show();
    }

    private void askContainerNumber() {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setText(String.valueOf(containerId()));
        field.setSelectAllOnFocus(true);
        LinearLayout box = new LinearLayout(this);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);
        box.addView(field, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        dialogOpen = true;
        dialog().setTitle("Container number")
                .setMessage("The number of the " + engineName() + " container this game should use.")
                .setView(box)
                .setPositiveButton("Save & start", (x, w) -> {
                    try {
                        int n = Integer.parseInt(field.getText().toString().trim());
                        if (n > 0) getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_CONTAINER, n).apply();
                    } catch (NumberFormatException ignored) {
                    }
                    dialogOpen = false;
                    startGame(false);
                })
                .setNegativeButton("Cancel", (x, w) -> finish())
                .show();
    }

    private void openAllFilesAccess(String enginePackage) {
        Uri pkg = Uri.parse("package:" + enginePackage);
        Intent[] tries = {
                Build.VERSION.SDK_INT >= 30 ? new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg) : null,
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg),
        };
        for (Intent i : tries) {
            if (i == null) continue;
            try {
                startActivity(i);
                return;
            } catch (ActivityNotFoundException ignored) {
            }
        }
    }

    // ---------------------------------------------------------------- messages

    private void showEngineMissing(String enginePackage) {
        boolean factoryInstalled = isInstalled(FACTORY_PACKAGE);
        AlertDialog.Builder b = dialog()
                .setTitle(config.optString("name", "This game") + " needs its engine")
                .setMessage("This game runs through " + engineName() + " (" + enginePackage + "), which isn't installed.\n\n"
                        + "Open GamePorter and tap \"Download & install\" in the Engine section, "
                        + "then open the engine once to finish its setup.")
                .setNegativeButton("Close", (d, w) -> finish());
        if (factoryInstalled) {
            b.setPositiveButton("Open GamePorter", (d, w) -> {
                Intent i = getPackageManager().getLaunchIntentForPackage(FACTORY_PACKAGE);
                if (i != null) startActivity(i);
                finish();
            });
        }
        dialogOpen = true;
        b.show();
    }

    private void showMessage(String title, String message) {
        dialogOpen = true;
        dialog().setTitle(title).setMessage(message).setPositiveButton("OK", (d, w) -> finish()).show();
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setOnCancelListener(d -> finish());
    }

    private Button actionButton(String label, View.OnClickListener onClick) {
        Button b = new Button(this, null, 0, android.R.style.Widget_DeviceDefault_Button_Borderless_Colored);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(onClick);
        return b;
    }

    private View wrapScroll(View v) {
        ScrollView s = new ScrollView(this);
        s.addView(v);
        return s;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
