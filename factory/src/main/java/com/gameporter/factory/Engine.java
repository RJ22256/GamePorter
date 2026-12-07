package com.gameporter.factory;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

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

/**
 * The Windows runtime the game apps hand off to: Winlator Cmod (Wine + Box64 + DXVK +
 * Turnip drivers, open source). GamePorter downloads its newest release from GitHub.
 */
public final class Engine {

    public static final String RELEASES_API = "https://api.github.com/repos/coffincolors/winlator/releases/latest";
    public static final String RELEASES_PAGE = "https://github.com/coffincolors/winlator/releases";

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

    /** Installed version name, or null if the engine isn't installed. */
    public static String installedVersion(Context context, String packageName) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(packageName, 0);
            return info.versionName == null ? "?" : info.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** APK files attached to the latest Winlator Cmod release. */
    public static List<Asset> latestApks() throws IOException {
        HttpURLConnection c = open(RELEASES_API);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            if (c.getResponseCode() != 200) throw new IOException("GitHub answered " + c.getResponseCode());
            JSONObject release = new JSONObject(readString(c.getInputStream()));
            String tag = release.optString("name", release.optString("tag_name"));
            JSONArray assets = release.optJSONArray("assets");
            List<Asset> apks = new ArrayList<>();
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name").toLowerCase().endsWith(".apk")) {
                        apks.add(new Asset(a.optString("name"), a.optString("browser_download_url"), a.optLong("size"), tag));
                    }
                }
            }
            return apks;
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
