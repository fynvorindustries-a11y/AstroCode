package com.astrolauncher.atlas;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal NBT (Named Binary Tag) reader for the tags the World Atlas needs: compounds,
 * lists, strings, numbers and numeric arrays. Not a general-purpose library — just enough
 * to walk level.dat, playerdata and chunk data (1.18+ format).
 *
 * Values map to: Byte/Short/Integer/Long/Float/Double, String, byte[], int[], long[],
 * List&lt;Object&gt; and Map&lt;String,Object&gt; (insertion ordered).
 */
final class NbtReader {

    private final ByteBuffer buf;

    private NbtReader(byte[] data) {
        this.buf = ByteBuffer.wrap(data);
    }

    static Map<String, Object> parse(byte[] data) throws IOException {
        NbtReader reader = new NbtReader(data);
        int type = reader.u8();
        if (type != 10) {
            throw new IOException("NBT root is not a compound (type " + type + ")");
        }
        reader.string(); // root name, usually empty
        return reader.compound();
    }

    private int u8() throws IOException {
        if (!buf.hasRemaining()) throw new IOException("Unexpected end of NBT data");
        return buf.get() & 0xFF;
    }

    private String string() throws IOException {
        if (buf.remaining() < 2) throw new IOException("Unexpected end of NBT string");
        int len = buf.getShort() & 0xFFFF;
        if (len < 0 || len > buf.remaining()) {
            throw new IOException("Bad NBT string length " + len);
        }
        byte[] bytes = new byte[len];
        buf.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private Map<String, Object> compound() throws IOException {
        Map<String, Object> map = new LinkedHashMap<>();
        while (true) {
            int type = u8();
            if (type == 0) {
                return map;
            }
            String name = string();
            map.put(name, payload(type));
        }
    }

    private Object payload(int type) throws IOException {
        switch (type) {
            case 1:
                return buf.get();
            case 2:
                return buf.getShort();
            case 3:
                return buf.getInt();
            case 4:
                return buf.getLong();
            case 5:
                return buf.getFloat();
            case 6:
                return buf.getDouble();
            case 7: {
                int len = buf.getInt();
                byte[] bytes = new byte[len];
                buf.get(bytes);
                return bytes;
            }
            case 8:
                return string();
            case 9: {
                int elemType = u8();
                int len = buf.getInt();
                List<Object> list = new ArrayList<>(Math.max(0, Math.min(len, 1 << 20)));
                for (int i = 0; i < len; i++) {
                    list.add(payload(elemType));
                }
                return list;
            }
            case 10:
                return compound();
            case 11: {
                int len = buf.getInt();
                int[] array = new int[len];
                for (int i = 0; i < len; i++) {
                    array[i] = buf.getInt();
                }
                return array;
            }
            case 12: {
                int len = buf.getInt();
                long[] array = new long[len];
                for (int i = 0; i < len; i++) {
                    array[i] = buf.getLong();
                }
                return array;
            }
            default:
                throw new IOException("Unknown NBT tag type " + type);
        }
    }
}
