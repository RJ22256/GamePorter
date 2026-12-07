package com.gameporter.factory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.android.apksig.ApkVerifier;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;
import java.io.DataOutputStream;

/**
 * Runs the whole on-phone pipeline on the real template APK (on the JVM), then checks
 * the result with apksig's verifier and, when the Android SDK is around, with aapt2,
 * which parses the APK the way Android's package manager does.
 */
public class GameApkBuildTest {

    @Test
    public void buildsSignsAndVerifiesAGameApp() throws Exception {
        File template = new File("build/generated/templateAssets/template.apk");
        assertTrue("template.apk missing at " + template.getAbsolutePath(), template.isFile());
        File dir = Files.createTempDirectory("gameporter").toFile();

        String label = "Hollow Knight: Silksong";
        ApkFactory.Spec spec = new ApkFactory.Spec();
        spec.packageName = ApkFactory.packageFor(label);
        spec.label = label;
        spec.versionCode = (int) (System.currentTimeMillis() / 60_000L);
        spec.gameJson = "{\"name\":\"Hollow Knight: Silksong\",\"windowsExePath\":\"D:\\\\Games\\\\Silksong\\\\Hollow Knight Silksong.exe\",\"containerId\":1}"
                .getBytes(StandardCharsets.UTF_8);
        spec.icons = (role, w, h) -> solidPng(w, h, "fg".equals(role) ? 0xFF2050E0 : 0xFF000000);

        File unsigned = new File(dir, "unsigned.apk");
        File signed = new File(dir, "signed.apk");
        ApkFactory.build(template, unsigned, spec);
        SigningKey key = SigningKey.loadOrCreate(new File(dir, "keys"));
        ApkSigning.sign(unsigned, signed, key);

        ApkVerifier.Result result = new ApkVerifier.Builder(signed).build().verify();
        assertTrue("Signature errors: " + result.getErrors(), result.isVerified());
        // With minSdk 29 apksig checks only the newest scheme the device range supports (v3).
        assertTrue("v3 signature not verified", result.isVerifiedUsingV3Scheme());
        System.out.println("apksig: verified (v2=" + result.isVerifiedUsingV2Scheme()
                + ", v3=" + result.isVerifiedUsingV3Scheme() + "), package " + spec.packageName);

        File aapt2 = findAapt2();
        if (aapt2 == null) {
            System.out.println("aapt2 not found, skipping the badging check");
            return;
        }
        Process p = new ProcessBuilder(aapt2.getPath(), "dump", "badging", signed.getPath())
                .redirectErrorStream(true).start();
        String badging = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int code = p.waitFor();
        System.out.println(badging);
        assertEquals(badging, 0, code);
        assertTrue(badging, badging.contains("package: name='" + spec.packageName + "'"));
        assertTrue(badging, badging.contains("versionCode='" + spec.versionCode + "'"));
        assertTrue(badging, badging.contains("application-label:'" + label + "'"));
        assertTrue(badging, badging.contains("launchable-activity: name='com.gameporter.stub.LaunchActivity'"));
    }

    /** Minimal RGBA PNG writer (the unit-test classpath has no java.awt). */
    private static byte[] solidPng(int w, int h, int argb) throws java.io.IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (DeflaterOutputStream z = new DeflaterOutputStream(raw)) {
            byte[] rowBytes = new byte[1 + w * 4];
            for (int x = 0; x < w; x++) {
                rowBytes[1 + x * 4] = (byte) (argb >> 16);
                rowBytes[2 + x * 4] = (byte) (argb >> 8);
                rowBytes[3 + x * 4] = (byte) argb;
                rowBytes[4 + x * 4] = (byte) (argb >>> 24);
            }
            for (int y = 0; y < h; y++) z.write(rowBytes);
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(png);
        d.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        DataOutputStream i = new DataOutputStream(ihdr);
        i.writeInt(w);
        i.writeInt(h);
        i.write(new byte[]{8, 6, 0, 0, 0});
        chunk(d, "IHDR", ihdr.toByteArray());
        chunk(d, "IDAT", raw.toByteArray());
        chunk(d, "IEND", new byte[0]);
        return png.toByteArray();
    }

    private static void chunk(DataOutputStream d, String type, byte[] data) throws java.io.IOException {
        byte[] t = type.getBytes(StandardCharsets.US_ASCII);
        d.writeInt(data.length);
        d.write(t);
        d.write(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        d.writeInt((int) crc.getValue());
    }

    private static File findAapt2() {
        for (String var : new String[]{"ANDROID_HOME", "ANDROID_SDK_ROOT"}) {
            String sdk = System.getenv(var);
            if (sdk == null) continue;
            File[] versions = new File(sdk, "build-tools").listFiles();
            if (versions == null) continue;
            Arrays.sort(versions);
            for (int i = versions.length - 1; i >= 0; i--) {
                File tool = new File(versions[i], "aapt2");
                if (tool.canExecute()) return tool;
            }
        }
        return null;
    }
}
