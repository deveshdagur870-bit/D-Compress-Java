package com.dcompress.core;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Adaptive Selection Engine.
 *
 * Analyzes a file (extension + actual byte content) and decides which
 * compression algorithm is likely to perform best, instead of always using
 * one fixed algorithm. This is the "adaptive" part of D-Compress.
 *
 * Strategy:
 * 1. Look at file extension for a quick hint (text vs image vs already-compressed).
 * 2. Compute Shannon entropy of the content -- high entropy (~8 bits/byte) means
 *    the data is already compressed/encrypted/random, so we skip heavy
 *    compression and just store it.
 * 3. Estimate "runniness" (average run length of repeated bytes) to decide
 *    between RLE (great for long uniform runs, e.g. simple bitmaps) and
 *    LZ77/Huffman (better for text and structured data).
 * 4. As a tie-breaker / verification step, the engine can also actually try
 *    more than one algorithm on the data and pick whichever compresses better
 *    (see selectBestByTrial).
 */
public class AdaptiveEngine {

    public static final Set<String> TEXT_EXTENSIONS = new HashSet<>(Arrays.asList(
            ".txt", ".csv", ".json", ".xml", ".log", ".md", ".c", ".cpp",
            ".py", ".java", ".html", ".css", ".js"));

    public static final Set<String> IMAGE_RAW_EXTENSIONS = new HashSet<>(Arrays.asList(
            ".bmp", ".ppm", ".pgm", ".raw"));

    public static final Set<String> ALREADY_COMPRESSED_EXTENSIONS = new HashSet<>(Arrays.asList(
            ".jpg", ".jpeg", ".png", ".gif", ".zip", ".gz",
            ".mp3", ".mp4", ".7z", ".rar", ".webp"));

    private static final double ENTROPY_HIGH_THRESHOLD = 7.5;
    private static final int SAMPLE_SIZE = 65536;

    public static class FileAnalysis {
        public String extension;
        public int size;
        public double entropy;
        public double avgRunLength;
        public boolean isTextExt;
        public boolean isRawImageExt;
        public boolean isPrecompressedExt;
    }

    public static double shannonEntropy(byte[] data) {
        if (data.length == 0) return 0.0;
        Map<Integer, Integer> freq = new HashMap<>();
        for (byte b : data) {
            freq.merge(b & 0xFF, 1, Integer::sum);
        }
        double entropy = 0.0;
        int length = data.length;
        for (int count : freq.values()) {
            double p = (double) count / length;
            entropy -= p * (Math.log(p) / Math.log(2));
        }
        return entropy;
    }

    public static double averageRunLength(byte[] data) {
        if (data.length == 0) return 0.0;
        int currentLen = 1;
        int totalRuns = 0;
        long totalLen = 0;
        for (int i = 1; i < data.length; i++) {
            if (data[i] == data[i - 1]) {
                currentLen++;
            } else {
                totalRuns++;
                totalLen += currentLen;
                currentLen = 1;
            }
        }
        totalRuns++;
        totalLen += currentLen;
        return (double) totalLen / totalRuns;
    }

    private static String getExtension(String filepath) {
        int dot = filepath.lastIndexOf('.');
        int slash = Math.max(filepath.lastIndexOf('/'), filepath.lastIndexOf('\\'));
        if (dot > slash && dot != -1) {
            return filepath.substring(dot).toLowerCase();
        }
        return "";
    }

    public static FileAnalysis analyze(String filepath, byte[] data) {
        FileAnalysis info = new FileAnalysis();
        info.extension = getExtension(filepath);
        info.size = data.length;

        byte[] sample = data.length > SAMPLE_SIZE ? Arrays.copyOf(data, SAMPLE_SIZE) : data;
        info.entropy = shannonEntropy(sample);
        info.avgRunLength = averageRunLength(sample);
        info.isTextExt = TEXT_EXTENSIONS.contains(info.extension);
        info.isRawImageExt = IMAGE_RAW_EXTENSIONS.contains(info.extension);
        info.isPrecompressedExt = ALREADY_COMPRESSED_EXTENSIONS.contains(info.extension);
        return info;
    }

    /** Rule-based adaptive selection. Returns one of: "huffman", "lz77", "rle", "store". */
    public static String selectAlgorithm(String filepath, byte[] data) {
        if (data.length == 0) return "store";

        FileAnalysis info = analyze(filepath, data);

        // 1. Already-compressed / encrypted file extensions -> don't waste time recompressing
        if (info.isPrecompressedExt) {
            return "store";
        }

        // 2. Long uniform runs -> RLE shines, REGARDLESS of raw byte-value entropy.
        //    (A file can have high per-byte entropy -- many distinct values --
        //    while still being extremely run-length-redundant, e.g. 200 distinct
        //    colors each repeated 100 times in a row. Check this before the
        //    generic entropy gate so RLE-friendly data isn't wrongly "stored".)
        if (info.isRawImageExt || info.avgRunLength >= 8) {
            return "rle";
        }

        // 3. High entropy with no run structure -> likely already compressed/
        //    encrypted/random data, so skip compression entirely.
        if (info.entropy >= ENTROPY_HIGH_THRESHOLD) {
            return "store";
        }

        // 4. Text and structured/source-code files -> LZ77 captures repeated
        //    words/phrases better than plain Huffman
        if (info.isTextExt || info.avgRunLength < 3) {
            return "lz77";
        }

        // 4. Default fallback -> Huffman (good general-purpose entropy coder)
        return "huffman";
    }

    public static byte[] compressWith(String algorithm, byte[] data) throws Exception {
        switch (algorithm) {
            case "store": return data;
            case "huffman": return Huffman.compress(data);
            case "lz77": return LZ77.compress(data);
            case "rle": return RLE.compress(data);
            default: throw new IllegalArgumentException("Unknown algorithm: " + algorithm);
        }
    }

    public static byte[] decompressWith(String algorithm, byte[] data) {
        switch (algorithm) {
            case "store": return data;
            case "huffman": return Huffman.decompress(data);
            case "lz77": return LZ77.decompress(data);
            case "rle": return RLE.decompress(data);
            default: throw new IllegalArgumentException("Unknown algorithm: " + algorithm);
        }
    }

    public static class TrialResult {
        public String algorithm;
        public byte[] output;
    }

    /**
     * Optional heavier-but-smarter mode: actually compress with a few candidate
     * algorithms and keep whichever gives the smallest output.
     */
    public static TrialResult selectBestByTrial(String filepath, byte[] data) throws Exception {
        TrialResult result = new TrialResult();

        if (data.length == 0) {
            result.algorithm = "store";
            result.output = new byte[0];
            return result;
        }

        FileAnalysis info = analyze(filepath, data);
        if (info.isPrecompressedExt) {
            // Known-compressed formats (jpg, mp3, zip, ...) -- not worth trying,
            // recompressing them essentially never helps.
            result.algorithm = "store";
            result.output = data;
            return result;
        }

        // Trial mode's entire purpose is to bypass heuristics and empirically
        // measure every candidate, so (unlike the rule-based selectAlgorithm)
        // we don't skip candidates just because raw byte-value entropy looks
        // high -- a file can still be very run-length-redundant even with
        // high per-byte entropy (see selectAlgorithm's comment for the RLE case).
        String[] candidates = {"huffman", "lz77", "rle"};
        String bestAlgo = "store";
        byte[] bestOutput = data;

        for (String algo : candidates) {
            try {
                byte[] compressed = compressWith(algo, data);
                if (compressed.length < bestOutput.length) {
                    bestAlgo = algo;
                    bestOutput = compressed;
                }
            } catch (Exception ignored) {
                // skip candidate on failure
            }
        }

        result.algorithm = bestAlgo;
        result.output = bestOutput;
        return result;
    }
}
