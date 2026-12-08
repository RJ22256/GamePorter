package com.gameporter.factory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Turns the template APK into an (unsigned) APK for one game: new package name,
 * new label, new icon layers and an assets/game.json describing the game.
 * Pure Java, so it can be unit-tested off-device.
 */
public final class ApkFactory {

    public static final String TEMPLATE_PACKAGE = "com.gameporter.template";
    public static final String TEMPLATE_LABEL = "GamePorter Template";

    /** Draws an icon layer ("fg" or "bg") at the exact pixel size of the one it replaces. */
    public interface IconRenderer {
        byte[] render(String role, int width, int height) throws IOException;
    }

    public static final class Spec {
        public String packageName;
        public String label;
        public int versionCode;
        public byte[] gameJson;
        public IconRenderer icons;
    }

    private ApkFactory() {}

    public static void build(File template, File unsignedOut, Spec spec) throws IOException {
        if (!isValidPackageName(spec.packageName)) throw new IOException("Invalid package name: " + spec.packageName);
        Set<String> iconRolesReplaced = new HashSet<>();

        try (ZipFile zip = new ZipFile(template); ZipWriter out = new ZipWriter(unsignedOut)) {
            for (Enumeration<? extends ZipEntry> en = zip.entries(); en.hasMoreElements(); ) {
                ZipEntry entry = en.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || isSignatureFile(name) || name.equals("assets/game.json")) continue;
                byte[] data = readAll(zip.getInputStream(entry));

                if (name.equals("AndroidManifest.xml")) {
                    byte[] patched = AxmlPatcher.patch(data,
                            s -> rewriteString(s, spec.packageName, spec.label),
                            Collections.singletonMap(AxmlPatcher.ATTR_VERSION_CODE, spec.versionCode));
                    out.addDeflated(name, patched);
                    continue;
                }

                String role = name.endsWith(".png") ? Png.iconRole(data, name) : null;
                if (role != null && spec.icons != null) {
                    int[] size = Png.size(data);
                    out.addStored(name, spec.icons.render(role, size[0], size[1]), 4);
                    iconRolesReplaced.add(role);
                    continue;
                }

                if (name.equals("resources.arsc")) {
                    out.addStored(name, data, 4);
                } else if (entry.getMethod() == ZipEntry.STORED) {
                    out.addStored(name, data, name.endsWith(".so") ? 4096 : 4);
                } else {
                    out.addDeflated(name, data);
                }
            }
            out.addDeflated("assets/game.json", spec.gameJson);
        }

        if (spec.icons != null && !iconRolesReplaced.contains("fg")) {
            throw new IOException("Couldn't find the icon inside the template app");
        }
    }

    static String rewriteString(String s, String packageName, String label) {
        if (s.equals(TEMPLATE_LABEL)) return label;
        if (s.equals(TEMPLATE_PACKAGE) || s.startsWith(TEMPLATE_PACKAGE + ".")) {
            return packageName + s.substring(TEMPLATE_PACKAGE.length());
        }
        return s;
    }

    private static boolean isSignatureFile(String name) {
        if (!name.startsWith("META-INF/")) return false;
        String upper = name.toUpperCase(Locale.ROOT);
        return upper.equals("META-INF/MANIFEST.MF") || upper.endsWith(".SF") || upper.endsWith(".RSA")
                || upper.endsWith(".DSA") || upper.endsWith(".EC");
    }

    public static boolean isValidPackageName(String pkg) {
        if (pkg == null || pkg.length() > 200) return false;
        String[] parts = pkg.split("\\.", -1);
        if (parts.length < 2) return false;
        for (String p : parts) {
            if (!p.matches("[A-Za-z][A-Za-z0-9_]*")) return false;
        }
        return true;
    }

    /** "Half-Life 2: Episode One" becomes com.gameporter.game.halflife2episodeone */
    public static String packageFor(String gameName) {
        String slug = gameName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (slug.isEmpty()) slug = "game" + Integer.toHexString(gameName.hashCode() & 0xFFFFFF);
        if (!Character.isLetter(slug.charAt(0))) slug = "g" + slug;
        if (slug.length() > 48) slug = slug.substring(0, 48);
        return "com.gameporter.game." + slug;
    }

    static byte[] readAll(InputStream in) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = s.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }

    /** Tiny PNG reader: size from IHDR, and the GamePorter role marker from tEXt. */
    static final class Png {
        static int[] size(byte[] png) {
            return new int[]{be32(png, 16), be32(png, 20)};
        }

        static String iconRole(byte[] png, String entryName) {
            if (png.length < 33 || (png[1] != 'P' || png[2] != 'N' || png[3] != 'G')) return null;
            int pos = 8;
            while (pos + 12 <= png.length) {
                int len = be32(png, pos);
                String type = new String(png, pos + 4, 4, StandardCharsets.ISO_8859_1);
                if (len < 0 || pos + 12 + len > png.length) break;
                if (type.equals("tEXt")) {
                    String text = new String(png, pos + 8, len, StandardCharsets.ISO_8859_1);
                    if (text.startsWith("GamePorter\0")) return text.substring(11);
                }
                if (type.equals("IDAT") || type.equals("IEND")) break;
                pos += 12 + len;
            }
            // Fallback if the marker was stripped: go by file name.
            String base = entryName.substring(entryName.lastIndexOf('/') + 1);
            if (base.equals("ic_launcher_fg.png")) return "fg";
            if (base.equals("ic_launcher_bg.png")) return "bg";
            return null;
        }

        private static int be32(byte[] b, int at) {
            return ((b[at] & 0xFF) << 24) | ((b[at + 1] & 0xFF) << 16) | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
        }
    }
}
