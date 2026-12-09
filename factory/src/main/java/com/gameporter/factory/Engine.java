package com.gameporter.factory;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Windows runtimes the game apps can hand off to. Both are open-source Winlator
 * forks whose game screen accepts a ".desktop" shortcut from other apps:
 *
 *  - WinSys: our own tablet build of Winlator Ludashi (github.com/RJ22256/WinSys), tuned for
 *    16:10 Mali tablets, with per-game shader precompile.
 *  - Winlator Mali: tuned for Mali GPUs (MediaTek Dimensity, Exynos, Tensor). Emulates the
 *    BCn texture formats Mali lacks, which is what breaks DXVK on those chips.
 *  - Winlator Cmod: tuned for Snapdragon/Adreno (Turnip drivers).
 *
 * (Official Winlator has Mali support too, but other apps can't start games in it.)
 */
public final class Engine {

    public static final class Preset {
        public final String id;
        public final String name;
        public final String forChips;
        public final String packageName;
        public final String activity;
        public final String releasesApi;
        public final String releasesPage;
        /** New containers map the whole internal storage to F: (as well as Download to D:). */
        public final boolean internalStorageIsF;
        /** DXVK and VKD3D are one combined "dxvk+vkd3d" choice in this engine. */
        public final boolean combinedDxvkVkd3d;

        Preset(String id, String name, String forChips, String packageName, String activity,
               String repo, boolean internalStorageIsF, boolean combinedDxvkVkd3d) {
            this.id = id;
            this.name = name;
            this.forChips = forChips;
            this.packageName = packageName;
            this.activity = activity;
            this.releasesApi = "https://api.github.com/repos/" + repo + "/releases/latest";
            this.releasesPage = "https://github.com/" + repo + "/releases";
            this.internalStorageIsF = internalStorageIsF;
            this.combinedDxvkVkd3d = combinedDxvkVkd3d;
        }
    }

    public static final Preset WINSYS = new Preset("winsys", "WinSys", "16:10 tablets with Mali GPUs (e.g. Galaxy Tab S10 Ultra)",
            "com.winsys", "com.winlator.cmod.XServerDisplayActivity", "RJ22256/WinSys", true, true);
    public static final Preset MALI = new Preset("mali", "Winlator Mali", "MediaTek, Exynos, Tensor (Mali GPUs)",
            "com.winlator.mali", "com.winlator.cmod.XServerDisplayActivity", "GunaCharanTeja/WinlatorMali", true, true);
    public static final Preset CMOD = new Preset("cmod", "Winlator Cmod", "Snapdragon (Adreno GPUs)",
            "com.winlator.cmod", "com.winlator.cmod.XServerDisplayActivity", "coffincolors/winlator", false, false);
    public static final Preset[] PRESETS = {WINSYS, MALI, CMOD};

    public static final class Asset {
        public final String name;
        public final String url;
        public final long size;
        public final String release;

        Asset(String name, String url, long size, String release) {
            this.name = name;
            this.url = url;
            this.size = size;
            this.release = release;
        }
    }

    public interface Progress {
        void update(long done, long total);
    }

    private Engine() {}

    // ------------------------------------------------------------------ choosing

    /** True on Snapdragon chips (Adreno GPU). */
    public static boolean deviceHasAdreno() {
        String soc = Build.VERSION.SDK_INT >= 31 ? Build.SOC_MANUFACTURER : "";
        if (!soc.isEmpty()) return "QTI".equalsIgnoreCase(soc) || soc.toLowerCase(Locale.ROOT).contains("qualcomm");
        return Build.HARDWARE.toLowerCase(Locale.ROOT).contains("qcom");
    }

    public static String chipName() {
        String soc = Build.VERSION.SDK_INT >= 31 ? (Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL).trim() : "";
        return soc.isEmpty() ? Build.HARDWARE : soc;
    }

    public static Preset recommended() {
        return deviceHasAdreno() ? CMOD : WINSYS;
    }

    public static Preset selected(Context context) {
        String id = context.getSharedPreferences("engine", Context.MODE_PRIVATE).getString("preset", null);
        for (Preset p : PRESETS) if (p.id.equals(id)) return p;
        return recommended();
    }

    public static void select(Context context, Preset preset) {
        context.getSharedPreferences("engine", Context.MODE_PRIVATE).edit().putString("preset", preset.id).apply();
    }

    /** The preset whose app ID matches, or null for a custom engine. */
    public static Preset byPackage(String packageName) {
        for (Preset p : PRESETS) if (p.packageName.equals(packageName)) return p;
        return null;
    }

    // ------------------------------------------------------------------ installing

    /** Installed version name, or null if the app isn't installed. */
    public static String installedVersion(Context context, String packageName) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(packageName, 0);
            return info.versionName == null ? "?" : info.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** APK files attached to the engine's latest GitHub release (standard builds first). */
    public static List<Asset> latestApks(Preset preset) throws IOException {
        HttpURLConnection c = open(preset.releasesApi);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            if (c.getResponseCode() != 200) throw new IOException("GitHub answered " + c.getResponseCode());
            JSONObject release = new JSONObject(readString(c.getInputStream()));
            String tag = release.optString("name", release.optString("tag_name"));
            JSONArray assets = release.optJSONArray("assets");
            List<Asset> standard = new ArrayList<>();
            List<Asset> other = new ArrayList<>();
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    String name = a.optString("name");
                    String lower = name.toLowerCase(Locale.ROOT);
                    if (!lower.endsWith(".apk")) continue;
                    Asset asset = new Asset(name, a.optString("browser_download_url"), a.optLong("size"), tag);
                    // Ludashi/AnTuTu builds use other app IDs, so game apps wouldn't find them.
                    if (lower.contains("ludashi") || lower.contains("antutu")) other.add(asset);
                    else standard.add(asset);
                }
            }
            return standard.isEmpty() ? other : standard;
        } catch (org.json.JSONException e) {
            throw new IOException("Unexpected reply from GitHub", e);
        } finally {
            c.disconnect();
        }
    }

    public static void download(String url, File dest, Progress progress) throws IOException {
        HttpURLConnection c = open(url);
        try {
            if (c.getResponseCode() != 200) throw new IOException("Download failed: HTTP " + c.getResponseCode());
            long total = c.getContentLengthLong();
            File tmp = new File(dest.getPath() + ".part");
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[256 * 1024];
                long done = 0;
                long lastReport = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    if (done - lastReport > 512 * 1024) {
                        progress.update(done, total);
                        lastReport = done;
                    }
                }
                progress.update(done, total);
            }
            if (dest.exists() && !dest.delete()) throw new IOException("Can't replace " + dest);
            if (!tmp.renameTo(dest)) throw new IOException("Can't save " + dest);
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(20_000);
        c.setReadTimeout(60_000);
        c.setRequestProperty("User-Agent", "GamePorter");
        return c;
    }

    private static String readString(InputStream in) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = s.read(buf)) > 0) o.write(buf, 0, n);
            return o.toString(StandardCharsets.UTF_8.name());
        }
    }
}
