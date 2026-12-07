package com.gameporter.factory;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Minimal ZIP writer that aligns uncompressed entries the way zipalign does
 * (Android requires resources.arsc to be stored and 4-byte aligned, and native
 * libraries to be page aligned). Uses the same 0xD935 alignment extra field as
 * Google's tools.
 */
public final class ZipWriter implements Closeable {

    private static final int DOS_TIME = 0;            // 00:00:00
    private static final int DOS_DATE = (28 << 9) | (1 << 5) | 1; // 2008-01-01
    private static final int ALIGNMENT_EXTRA_ID = 0xD935;

    private static final class Entry {
        String name;
        byte[] nameBytes;
        int method;
        long crc;
        long compressedSize;
        long size;
        long localHeaderOffset;
    }

    private final OutputStream out;
    private long offset;
    private final List<Entry> entries = new ArrayList<>();

    public ZipWriter(File file) throws IOException {
        this.out = new BufferedOutputStream(new FileOutputStream(file), 64 * 1024);
    }

    /** Store without compression, aligning the data start to {@code alignment} bytes. */
    public void addStored(String name, byte[] data, int alignment) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(data);
        write(name, 0, crc.getValue(), data, data.length, alignment);
    }

    public void addDeflated(String name, byte[] data) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(data);
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
        deflater.setInput(data);
        deflater.finish();
        ByteArrayOutputStream compressed = new ByteArrayOutputStream(Math.max(64, data.length / 2));
        byte[] buf = new byte[64 * 1024];
        while (!deflater.finished()) {
            int n = deflater.deflate(buf);
            compressed.write(buf, 0, n);
        }
        deflater.end();
        write(name, 8, crc.getValue(), compressed.toByteArray(), data.length, 1);
    }

    private void write(String name, int method, long crc, byte[] payload, long size, int alignment) throws IOException {
        Entry e = new Entry();
        e.name = name;
        e.nameBytes = name.getBytes(StandardCharsets.UTF_8);
        e.method = method;
        e.crc = crc;
        e.compressedSize = payload.length;
        e.size = size;
        e.localHeaderOffset = offset;

        byte[] extra = new byte[0];
        if (alignment > 1) {
            long dataStart = offset + 30 + e.nameBytes.length;
            int minExtra = 6; // id(2) + size(2) + alignment(2)
            int pad = (int) ((alignment - ((dataStart + minExtra) % alignment)) % alignment);
            extra = new byte[minExtra + pad];
            ByteBuffer x = ByteBuffer.wrap(extra).order(ByteOrder.LITTLE_ENDIAN);
            x.putShort((short) ALIGNMENT_EXTRA_ID);
            x.putShort((short) (2 + pad));
            x.putShort((short) alignment);
        }

        ByteBuffer h = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(0x04034b50);
        h.putShort((short) (method == 8 ? 20 : 10));
        h.putShort((short) 0x0800); // UTF-8 names
        h.putShort((short) method);
        h.putShort((short) DOS_TIME);
        h.putShort((short) DOS_DATE);
        h.putInt((int) crc);
        h.putInt((int) e.compressedSize);
        h.putInt((int) size);
        h.putShort((short) e.nameBytes.length);
        h.putShort((short) extra.length);
        emit(h.array());
        emit(e.nameBytes);
        emit(extra);
        emit(payload);
        entries.add(e);
    }

    private void emit(byte[] b) throws IOException {
        out.write(b);
        offset += b.length;
    }

    @Override
    public void close() throws IOException {
        long cdStart = offset;
        for (Entry e : entries) {
            ByteBuffer c = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN);
            c.putInt(0x02014b50);
            c.putShort((short) 20);
            c.putShort((short) (e.method == 8 ? 20 : 10));
            c.putShort((short) 0x0800);
            c.putShort((short) e.method);
            c.putShort((short) DOS_TIME);
            c.putShort((short) DOS_DATE);
            c.putInt((int) e.crc);
            c.putInt((int) e.compressedSize);
            c.putInt((int) e.size);
            c.putShort((short) e.nameBytes.length);
            c.putShort((short) 0); // extra
            c.putShort((short) 0); // comment
            c.putShort((short) 0); // disk
            c.putShort((short) 0); // internal attrs
            c.putInt(0);           // external attrs
            c.putInt((int) e.localHeaderOffset);
            emit(c.array());
            emit(e.nameBytes);
        }
        long cdSize = offset - cdStart;
        ByteBuffer end = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
        end.putInt(0x06054b50);
        end.putShort((short) 0);
        end.putShort((short) 0);
        end.putShort((short) entries.size());
        end.putShort((short) entries.size());
        end.putInt((int) cdSize);
        end.putInt((int) cdStart);
        end.putShort((short) 0);
        emit(end.array());
        out.close();
    }
}
