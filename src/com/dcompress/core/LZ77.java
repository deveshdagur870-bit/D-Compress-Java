package com.dcompress.core;

import java.io.ByteArrayOutputStream;

/**
 * LZ77 (sliding window) compression.
 *
 * Finds repeated sequences within a sliding window and replaces them with
 * (offset, length) back-references. Best suited for data with repetitive
 * patterns over moderate distances -- source code, logs, structured binaries.
 */
public class LZ77 {

    private static final int WINDOW_SIZE = 4096;
    private static final int MAX_MATCH_LEN = 255;
    private static final int MIN_MATCH_LEN = 3;

    private static int[] findLongestMatch(byte[] data, int pos) {
        int end = data.length;
        int bestLen = 0;
        int bestOffset = 0;

        int windowStart = Math.max(0, pos - WINDOW_SIZE);
        int maxLen = Math.min(MAX_MATCH_LEN, end - pos);

        if (maxLen < MIN_MATCH_LEN) {
            return new int[]{0, 0};
        }

        for (int start = windowStart; start < pos; start++) {
            int length = 0;
            while (length < maxLen && data[start + length] == data[pos + length]) {
                length++;
            }
            if (length > bestLen) {
                bestLen = length;
                bestOffset = pos - start;
            }
        }

        if (bestLen < MIN_MATCH_LEN) {
            return new int[]{0, 0};
        }
        return new int[]{bestOffset, bestLen};
    }

    /**
     * Output format: [4 bytes original_len][stream of tokens]
     * Token = flag(1 byte): 0 -> literal byte follows (1 byte)
     *                       1 -> match follows: offset(2 bytes) + length(1 byte)
     */
    public static byte[] compress(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeInt(out, data.length);

        int pos = 0;
        int n = data.length;
        while (pos < n) {
            int[] match = findLongestMatch(data, pos);
            int offset = match[0];
            int length = match[1];
            if (length >= MIN_MATCH_LEN) {
                out.write(1);
                out.write((offset >>> 8) & 0xFF);
                out.write(offset & 0xFF);
                out.write(length);
                pos += length;
            } else {
                out.write(0);
                out.write(data[pos]);
                pos += 1;
            }
        }
        return out.toByteArray();
    }

    public static byte[] decompress(byte[] blob) {
        int originalLen = readInt(blob, 0);
        int pos = 4;
        byte[] result = new byte[originalLen];
        int resultIdx = 0;

        while (resultIdx < originalLen) {
            int flag = blob[pos] & 0xFF;
            pos += 1;
            if (flag == 0) {
                result[resultIdx++] = blob[pos];
                pos += 1;
            } else {
                int offset = ((blob[pos] & 0xFF) << 8) | (blob[pos + 1] & 0xFF);
                pos += 2;
                int length = blob[pos] & 0xFF;
                pos += 1;
                int start = resultIdx - offset;
                for (int i = 0; i < length; i++) {
                    result[resultIdx] = result[start + i];
                    resultIdx++;
                }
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
