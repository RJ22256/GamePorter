package com.gameporter.factory;

import com.android.apksig.ApkSigner;

import java.io.File;
import java.util.Collections;

/** Signs a built game APK with GamePorter's game key (APK Signature Scheme v2 + v3). */
public final class ApkSigning {

    private ApkSigning() {}

    public static void sign(File unsigned, File signed, SigningKey key) throws Exception {
        ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder(
                "GAMEPORTER", key.privateKey, Collections.singletonList(key.certificate)).build();
        new ApkSigner.Builder(Collections.singletonList(signer))
                .setInputApk(unsigned)
                .setOutputApk(signed)
                .setMinSdkVersion(29)
                .setV1SigningEnabled(false)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .build()
                .sign();
    }
}
