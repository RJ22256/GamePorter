package com.gameporter.factory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.android.apksig.ApkVerifier;

import org.junit.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import javax.imageio.ImageIO;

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
        spec.icons = (role, w, h) -> {
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        };

        File unsigned = new File(dir, "unsigned.apk");
        File signed = new File(dir, "signed.apk");
        ApkFactory.build(template, unsigned, spec);
        SigningKey key = SigningKey.loadOrCreate(new File(dir, "keys"));
        ApkSigning.sign(unsigned, signed, key);

        ApkVerifier.Result result = new ApkVerifier.Builder(signed).build().verify();
        assertTrue("Signature errors: " + result.getErrors(), result.isVerified());
        assertTrue(result.isVerifiedUsingV2Scheme());
        assertTrue(result.isVerifiedUsingV3Scheme());
        System.out.println("apksig: verified v2+v3, package " + spec.packageName);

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
