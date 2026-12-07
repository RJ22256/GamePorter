package com.gameporter.factory;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Edits a compiled (binary) AndroidManifest.xml without decompiling it.
 *
 * Two kinds of edit are supported, which is all GamePorter needs:
 *  - rewriting strings in the string pool (package name, app label), which changes
 *    every attribute that refers to them;
 *  - overriding integer attributes of the root &lt;manifest&gt; element (versionCode).
 *
 * Format reference: frameworks/base/libs/androidfw/include/androidfw/ResourceTypes.h
 */
public final class AxmlPatcher {

    public interface StringRewriter {
        /** Return the replacement, or the same string to leave it unchanged. */
        String rewrite(String original);
    }

    public static final int ATTR_VERSION_CODE = 0x0101021b;

    private static final int RES_XML_TYPE = 0x0003;
    private static final int RES_STRING_POOL_TYPE = 0x0001;
    private static final int RES_XML_RESOURCE_MAP_TYPE = 0x0180;
    private static final int RES_XML_START_ELEMENT_TYPE = 0x0102;
    private static final int UTF8_FLAG = 1 << 8;
    private static final int SORTED_FLAG = 1;
    private static final int TYPE_INT_DEC = 0x10;

    private AxmlPatcher() {}

    public static byte[] patch(byte[] axml, StringRewriter rewriter, Map<Integer, Integer> manifestIntAttrs) {
        ByteBuffer in = ByteBuffer.wrap(axml).order(ByteOrder.LITTLE_ENDIAN);
        if (u16(in, 0) != RES_XML_TYPE) throw new IllegalArgumentException("Not a binary XML file");
        int fileHeaderSize = u16(in, 2);
        int fileSize = in.getInt(4);
        if (fileSize > axml.length) throw new IllegalArgumentException("Truncated binary XML");

        int poolStart = fileHeaderSize;
        if (u16(in, poolStart) != RES_STRING_POOL_TYPE) throw new IllegalArgumentException("String pool not found");
        int poolHeaderSize = u16(in, poolStart + 2);
        int poolSize = in.getInt(poolStart + 4);
        int stringCount = in.getInt(poolStart + 8);
        int styleCount = in.getInt(poolStart + 12);
        int flags = in.getInt(poolStart + 16);
        int stringsStart = in.getInt(poolStart + 20);
        int stylesStart = in.getInt(poolStart + 24);
        boolean utf8 = (flags & UTF8_FLAG) != 0;

        // Decode, rewrite.
        List<String> strings = new ArrayList<>(stringCount);
        int offsetsAt = poolStart + poolHeaderSize;
        for (int i = 0; i < stringCount; i++) {
            int at = poolStart + stringsStart + in.getInt(offsetsAt + i * 4);
            strings.add(utf8 ? readUtf8(axml, at) : readUtf16(in, at));
        }
        boolean changed = false;
        for (int i = 0; i < strings.size(); i++) {
            String now = rewriter == null ? strings.get(i) : rewriter.rewrite(strings.get(i));
            if (now != null && !now.equals(strings.get(i))) {
                strings.set(i, now);
                changed = true;
            }
        }

        byte[] pool;
        if (changed) {
            byte[] styleOffsets = new byte[styleCount * 4];
            System.arraycopy(axml, offsetsAt + stringCount * 4, styleOffsets, 0, styleOffsets.length);
            byte[] styleData = new byte[0];
            if (styleCount > 0 && stylesStart > 0) {
                styleData = new byte[poolSize - stylesStart];
                System.arraycopy(axml, poolStart + stylesStart, styleData, 0, styleData.length);
            }
            pool = buildPool(strings, utf8, flags, styleCount, styleOffsets, styleData);
        } else {
            pool = new byte[poolSize];
            System.arraycopy(axml, poolStart, pool, 0, poolSize);
        }

        int restStart = poolStart + poolSize;
        byte[] rest = new byte[fileSize - restStart];
        System.arraycopy(axml, restStart, rest, 0, rest.length);
        if (manifestIntAttrs != null && !manifestIntAttrs.isEmpty()) {
            patchManifestAttributes(rest, strings, manifestIntAttrs);
        }

        ByteBuffer out = ByteBuffer.allocate(fileHeaderSize + pool.length + rest.length).order(ByteOrder.LITTLE_ENDIAN);
        out.put(axml, 0, fileHeaderSize);
        out.putInt(4, fileHeaderSize + pool.length + rest.length);
        out.position(fileHeaderSize);
        out.put(pool);
        out.put(rest);
        return out.array();
    }

    /** Lists every string in the pool. Handy for tests and debugging. */
    public static List<String> strings(byte[] axml) {
        List<String> found = new ArrayList<>();
        patch(axml, s -> { found.add(s); return s; }, null);
        return found;
    }

    // ------------------------------------------------------------------ string pool

    private static byte[] buildPool(List<String> strings, boolean utf8, int flags, int styleCount,
                                    byte[] styleOffsets, byte[] styleData) {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int[] offsets = new int[strings.size()];
        for (int i = 0; i < strings.size(); i++) {
            offsets[i] = data.size();
            byte[] enc = utf8 ? encodeUtf8(strings.get(i)) : encodeUtf16(strings.get(i));
            data.write(enc, 0, enc.length);
        }
        while (data.size() % 4 != 0) data.write(0);
        byte[] stringData = data.toByteArray();

        int headerSize = 28;
        int stringsStart = headerSize + strings.size() * 4 + styleCount * 4;
        int stylesStart = styleData.length > 0 ? stringsStart + stringData.length : 0;
        int size = stringsStart + stringData.length + styleData.length;
        while (size % 4 != 0) size++;

        ByteBuffer b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) RES_STRING_POOL_TYPE);
        b.putShort((short) headerSize);
        b.putInt(size);
        b.putInt(strings.size());
        b.putInt(styleCount);
        b.putInt(flags & ~SORTED_FLAG);
        b.putInt(stringsStart);
        b.putInt(stylesStart);
        for (int off : offsets) b.putInt(off);
        b.put(styleOffsets);
        b.put(stringData);
        b.put(styleData);
        return b.array();
    }

    private static String readUtf16(ByteBuffer in, int at) {
        int len = u16(in, at);
        int pos = at + 2;
        if ((len & 0x8000) != 0) {
            len = ((len & 0x7FFF) << 16) | u16(in, at + 2);
            pos += 2;
        }
        char[] chars = new char[len];
        for (int i = 0; i < len; i++) chars[i] = (char) u16(in, pos + i * 2);
        return new String(chars);
    }

    private static String readUtf8(byte[] b, int at) {
        int pos = at;
        // UTF-16 length (unused), then UTF-8 byte length; each 1 or 2 bytes.
        pos += ((b[pos] & 0x80) != 0) ? 2 : 1;
        int byteLen = b[pos] & 0xFF;
        if ((byteLen & 0x80) != 0) {
            byteLen = ((byteLen & 0x7F) << 8) | (b[pos + 1] & 0xFF);
            pos += 2;
        } else {
            pos += 1;
        }
        return new String(b, pos, byteLen, StandardCharsets.UTF_8);
    }

    private static byte[] encodeUtf16(String s) {
        int len = s.length();
        ByteBuffer b = ByteBuffer.allocate(4 + len * 2 + 2).order(ByteOrder.LITTLE_ENDIAN);
        if (len > 0x7FFF) {
            b.putShort((short) (0x8000 | (len >>> 16)));
            b.putShort((short) (len & 0xFFFF));
        } else {
            b.putShort((short) len);
        }
        for (int i = 0; i < len; i++) b.putChar(s.charAt(i));
        b.putShort((short) 0);
        byte[] out = new byte[b.position()];
        System.arraycopy(b.array(), 0, out, 0, out.length);
        return out;
    }

    private static byte[] encodeUtf8(String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        if (s.length() > 0x7FFF || bytes.length > 0x7FFF) throw new IllegalArgumentException("String too long");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        writeUtf8Len(o, s.length());
        writeUtf8Len(o, bytes.length);
        o.write(bytes, 0, bytes.length);
        o.write(0);
        return o.toByteArray();
    }

    private static void writeUtf8Len(ByteArrayOutputStream o, int len) {
        if (len > 0x7F) {
            o.write(0x80 | (len >>> 8));
            o.write(len & 0xFF);
        } else {
            o.write(len);
        }
    }

    // ------------------------------------------------------------------ elements

    private static void patchManifestAttributes(byte[] rest, List<String> strings, Map<Integer, Integer> values) {
        ByteBuffer b = ByteBuffer.wrap(rest).order(ByteOrder.LITTLE_ENDIAN);
        int[] resourceMap = new int[0];
        int pos = 0;
        while (pos + 8 <= rest.length) {
            int type = u16(b, pos);
            int headerSize = u16(b, pos + 2);
            int size = b.getInt(pos + 4);
            if (size < 8 || pos + size > rest.length) break;

            if (type == RES_XML_RESOURCE_MAP_TYPE) {
                resourceMap = new int[(size - headerSize) / 4];
                for (int i = 0; i < resourceMap.length; i++) resourceMap[i] = b.getInt(pos + headerSize + i * 4);
            } else if (type == RES_XML_START_ELEMENT_TYPE) {
                int ext = pos + headerSize;
                int nameIdx = b.getInt(ext + 4);
                String name = nameIdx >= 0 && nameIdx < strings.size() ? strings.get(nameIdx) : "";
                if ("manifest".equals(name)) {
                    int attrStart = u16(b, ext + 8);
                    int attrSize = u16(b, ext + 10);
                    int attrCount = u16(b, ext + 12);
                    for (int i = 0; i < attrCount; i++) {
                        int a = ext + attrStart + i * attrSize;
                        int attrName = b.getInt(a + 4);
                        if (attrName < 0 || attrName >= resourceMap.length) continue;
                        Integer v = values.get(resourceMap[attrName]);
                        if (v == null) continue;
                        b.putInt(a + 8, -1);                 // no raw string value
                        b.putShort(a + 12, (short) 8);       // Res_value.size
                        b.put(a + 14, (byte) 0);
                        b.put(a + 15, (byte) TYPE_INT_DEC);
                        b.putInt(a + 16, v);
                    }
                    return; // only the root element
                }
            }
            pos += size;
        }
    }

    private static int u16(ByteBuffer b, int at) {
        return b.getShort(at) & 0xFFFF;
    }
}
