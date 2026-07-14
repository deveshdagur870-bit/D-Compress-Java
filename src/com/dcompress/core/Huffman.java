package com.dcompress.core;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Huffman Coding implementation.
 *
 * Builds a binary tree based on byte frequency and produces variable-length
 * prefix codes -- shorter codes for frequent bytes, longer for rare ones.
 * Best suited for text and other data with skewed byte-frequency distributions.
 */
public class Huffman {

    private static class Node implements Comparable<Node> {
        Integer byteVal; // null for internal nodes
        int freq;
        Node left, right;

        Node(Integer byteVal, int freq, Node left, Node right) {
            this.byteVal = byteVal;
            this.freq = freq;
            this.left = left;
            this.right = right;
        }

        @Override
        public int compareTo(Node other) {
            return Integer.compare(this.freq, other.freq);
        }
    }

    private static Node buildTree(Map<Integer, Integer> freqMap) {
        PriorityQueue<Node> heap = new PriorityQueue<>();
        for (Map.Entry<Integer, Integer> e : freqMap.entrySet()) {
            heap.add(new Node(e.getKey(), e.getValue(), null, null));
        }

        if (heap.size() == 1) {
            Node only = heap.poll();
            return new Node(null, only.freq, only, null);
        }

        while (heap.size() > 1) {
            Node left = heap.poll();
            Node right = heap.poll();
            heap.add(new Node(null, left.freq + right.freq, left, right));
        }
        return heap.poll();
    }

    private static void buildCodes(Node node, String prefix, Map<Integer, String> codes) {
        if (node == null) return;
        if (node.byteVal != null) {
            codes.put(node.byteVal, prefix.isEmpty() ? "0" : prefix);
            return;
        }
        buildCodes(node.left, prefix + "0", codes);
        buildCodes(node.right, prefix + "1", codes);
    }

    /**
     * Output format: [4 bytes original_len][2 bytes num_codes][2 bytes table_len]
     *                [table: value(1) + code_len(1) + code bits (packed)]
     *                [1 byte padding][encoded bitstream]
     */
    public static byte[] compress(byte[] data) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (data.length == 0) {
            writeInt(out, 0);
            writeShort(out, 0);
            writeShort(out, 0);
            out.write(0);
            return out.toByteArray();
        }

        Map<Integer, Integer> freqMap = new HashMap<>();
        for (byte b : data) {
            int v = b & 0xFF;
            freqMap.merge(v, 1, Integer::sum);
        }

        Node tree = buildTree(freqMap);
        Map<Integer, String> codes = new HashMap<>();
        buildCodes(tree, "", codes);

        StringBuilder bitString = new StringBuilder();
        for (byte b : data) {
            bitString.append(codes.get(b & 0xFF));
        }
        int padding = (8 - bitString.length() % 8) % 8;
        for (int i = 0; i < padding; i++) bitString.append('0');

        byte[] encodedBytes = new byte[bitString.length() / 8];
        for (int i = 0; i < encodedBytes.length; i++) {
            String byteStr = bitString.substring(i * 8, i * 8 + 8);
            encodedBytes[i] = (byte) Integer.parseInt(byteStr, 2);
        }

        ByteArrayOutputStream table = new ByteArrayOutputStream();
        for (Map.Entry<Integer, String> e : codes.entrySet()) {
            table.write(e.getKey());
            String code = e.getValue();
            table.write(code.length());
            int codePad = (8 - code.length() % 8) % 8;
            StringBuilder padded = new StringBuilder(code);
            for (int i = 0; i < codePad; i++) padded.append('0');
            for (int i = 0; i < padded.length(); i += 8) {
                table.write(Integer.parseInt(padded.substring(i, i + 8), 2));
            }
        }
        byte[] tableBytes = table.toByteArray();

        writeInt(out, data.length);
        writeShort(out, codes.size());
        writeShort(out, tableBytes.length);
        out.write(tableBytes);
        out.write(padding);
        out.write(encodedBytes);

        return out.toByteArray();
    }

    public static byte[] decompress(byte[] blob) {
        int pos = 0;
        int originalLen = readInt(blob, pos); pos += 4;
        if (originalLen == 0) return new byte[0];

        int numCodes = readShort(blob, pos); pos += 2;
        int tableLen = readShort(blob, pos); pos += 2;
        byte[] tableBytes = new byte[tableLen];
        System.arraycopy(blob, pos, tableBytes, 0, tableLen);
        pos += tableLen;
        int padding = blob[pos] & 0xFF; pos += 1;

        Map<String, Integer> codeToByte = new HashMap<>();
        int ti = 0;
        for (int i = 0; i < numCodes; i++) {
            int byteVal = tableBytes[ti] & 0xFF;
            int codeLen = tableBytes[ti + 1] & 0xFF;
            ti += 2;
            int numCodeBytes = (codeLen + 7) / 8;
            StringBuilder bits = new StringBuilder();
            for (int j = 0; j < numCodeBytes; j++) {
                bits.append(String.format("%8s", Integer.toBinaryString(tableBytes[ti + j] & 0xFF)).replace(' ', '0'));
            }
            ti += numCodeBytes;
            codeToByte.put(bits.substring(0, codeLen), byteVal);
        }

        StringBuilder bitString = new StringBuilder();
        for (int i = pos; i < blob.length; i++) {
            bitString.append(String.format("%8s", Integer.toBinaryString(blob[i] & 0xFF)).replace(' ', '0'));
        }
        if (padding > 0) {
            bitString.setLength(bitString.length() - padding);
        }

        byte[] result = new byte[originalLen];
        int resultIdx = 0;
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < bitString.length() && resultIdx < originalLen; i++) {
            current.append(bitString.charAt(i));
            Integer val = codeToByte.get(current.toString());
            if (val != null) {
                result[resultIdx++] = (byte) (int) val;
                current.setLength(0);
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

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    private static int readInt(byte[] data, int pos) {
        return ((data[pos] & 0xFF) << 24) | ((data[pos + 1] & 0xFF) << 16)
                | ((data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
    }

    private static int readShort(byte[] data, int pos) {
        return ((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF);
    }
}
