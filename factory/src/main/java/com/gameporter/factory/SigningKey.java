package com.gameporter.factory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.io.ByteArrayInputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The key every generated game app is signed with. Created once on first use and
 * kept in GamePorter's private storage, so rebuilding a game installs as an update.
 * The self-signed certificate is assembled by hand (DER) because Android has no
 * public API for that outside the hardware keystore.
 */
public final class SigningKey {

    public final PrivateKey privateKey;
    public final X509Certificate certificate;

    private SigningKey(PrivateKey key, X509Certificate cert) {
        this.privateKey = key;
        this.certificate = cert;
    }

    public static synchronized SigningKey loadOrCreate(File dir) throws IOException, GeneralSecurityException {
        File keyFile = new File(dir, "games.pk8");
        File certFile = new File(dir, "games.cer");
        if (!keyFile.isFile() || !certFile.isFile()) {
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Can't create " + dir);
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048, new SecureRandom());
            KeyPair pair = gen.generateKeyPair();
            byte[] cert = selfSignedCertificate(pair, "GamePorter Games");
            Files.write(certFile.toPath(), cert);
            Files.write(keyFile.toPath(), pair.getPrivate().getEncoded());
        }
        PrivateKey key = KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(keyFile.toPath())));
        X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(Files.readAllBytes(certFile.toPath())));
        return new SigningKey(key, cert);
    }

    // ------------------------------------------------------------------ X.509 (DER)

    private static final byte[] OID_SHA256_RSA = {0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B};
    private static final byte[] OID_COMMON_NAME = {0x55, 0x04, 0x03};

    static byte[] selfSignedCertificate(KeyPair pair, String commonName) throws GeneralSecurityException {
        byte[] algorithm = seq(cat(tlv(0x06, OID_SHA256_RSA), tlv(0x05, new byte[0])));
        byte[] name = seq(tlv(0x31, seq(cat(tlv(0x06, OID_COMMON_NAME),
                tlv(0x0C, commonName.getBytes(java.nio.charset.StandardCharsets.UTF_8))))));
        long now = System.currentTimeMillis();
        byte[] validity = seq(cat(time(new Date(now - 86_400_000L)),
                time(new Date(now + 50L * 365 * 86_400_000L))));
        BigInteger serial = new BigInteger(63, new SecureRandom()).add(BigInteger.ONE);

        byte[] tbs = seq(cat(
                tlv(0xA0, tlv(0x02, new byte[]{2})),          // version v3
                tlv(0x02, serial.toByteArray()),
                algorithm,
                name,
                validity,
                name,
                pair.getPublic().getEncoded()));               // SubjectPublicKeyInfo

        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(pair.getPrivate());
        signer.update(tbs);
        byte[] sig = signer.sign();
        byte[] bitString = new byte[sig.length + 1]; // leading 0 = no unused bits
        System.arraycopy(sig, 0, bitString, 1, sig.length);
        return seq(cat(tbs, algorithm, tlv(0x03, bitString)));
    }

    private static byte[] time(Date d) {
        SimpleDateFormat f;
        int tag;
        Date limit = new Date(2524608000000L); // 2050-01-01: UTCTime before, GeneralizedTime after
        if (d.before(limit)) {
            f = new SimpleDateFormat("yyMMddHHmmss'Z'", Locale.ROOT);
            tag = 0x17;
        } else {
            f = new SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.ROOT);
            tag = 0x18;
        }
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return tlv(tag, f.format(d).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    private static byte[] seq(byte[] content) {
        return tlv(0x30, content);
    }

    private static byte[] tlv(int tag, byte[] content) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(tag);
        int len = content.length;
        if (len < 0x80) {
            o.write(len);
        } else if (len < 0x100) {
            o.write(0x81);
            o.write(len);
        } else if (len < 0x10000) {
            o.write(0x82);
            o.write(len >> 8);
            o.write(len & 0xFF);
        } else {
            o.write(0x83);
            o.write(len >> 16);
            o.write((len >> 8) & 0xFF);
            o.write(len & 0xFF);
        }
        o.write(content, 0, content.length);
        return o.toByteArray();
    }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }
}
