package com.dcompress.core;

import java.io.ByteArrayOutputStream;

/**
 * Run-Length Encoding (RLE).
 *
 * Replaces runs of identical bytes with (byte, count) pairs.
 * Best suited for images/bitmaps with large uniform regions (icons, simple
 * graphics, scanned documents) and other low-entropy repetitive data.
 */
public class RLE {

    private static final int MAX_RUN = 255;

    /** Output format: [4 bytes original_len][stream of (byte, count) pairs] */
    public static byte[] compress(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeInt(out, data.length);

        int n = data.length;
        int i = 0;
        while (i < n) {
            byte byteVal = data[i];
            int runLen = 1;
            while (i + runLen < n && data[i + runLen] == byteVal && runLen < MAX_RUN) {
                runLen++;
            }
            out.write(byteVal);
            out.write(runLen);
            i += runLen;
        }
        return out.toByteArray();
    }

    public static byte[] decompress(byte[] blob) {
        int originalLen = readInt(blob, 0);
        int pos = 4;
        byte[] result = new byte[originalLen];
        int resultIdx = 0;

        while (resultIdx < originalLen) {
            byte byteVal = blob[pos];
            int runLen = blob[pos + 1] & 0xFF;
            pos += 2;
            for (int i = 0; i < runLen; i++) {
                result[resultIdx++] = byteVal;
            }
        }
        return result;
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write((value >>> 24) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    private static int readInt(byte[] data, int pos) {
        return ((data[pos] & 0xFF) << 24) | ((data[pos + 1] & 0xFF) << 16)
                | ((data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
    }
}
