package com.dcompress.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * D-Compress Archive (.dcmp) format.
 *
 * Layout:
 *   MAGIC (4 bytes)              "DCA1"
 *   metadata_length (4 bytes, big-endian int)
 *   metadata (UTF-8 text, metadata_length bytes)
 *   -- concatenated data blocks follow, in the order listed in metadata --
 *
 * Metadata text format (simple, dependency-free -- no external JSON library):
 *   ENCRYPTED=true|false
 *   SALT=<hex>|NONE
 *   CREATED=<ISO timestamp>
 *   FILECOUNT=<n>
 *   <n lines, one per file, pipe-delimited>:
 *   name|algorithm|original_size|stored_size|checksum|offset|length
 */
public class Archive {

    private static final byte[] MAGIC = "DCA1".getBytes(StandardCharsets.US_ASCII);

    public static class FileEntry {
        public String name;
        public String algorithm;
        public long originalSize;
        public long storedSize;
        public String checksum;
        public long offset;
        public long length;
    }

    public static class FileSummary {
        public String name;
        public String algorithm;
        public long originalSize;
        public long compressedSize;
        public long storedSize;
        public double ratio;
    }

    public static class ArchiveSummary {
        public List<FileSummary> files = new ArrayList<>();
        public long totalOriginal = 0;
        public long totalStored = 0;
        public double overallRatio;
        public String outputPath;
        public boolean encrypted;
    }

    public static class ExtractResult {
        public String name;
        public String status;
        public String path;
        public long size;
    }

    public static ArchiveSummary createArchive(List<String> filePaths, String outputPath,
                                                String password, boolean useTrialSelection) throws Exception {
        boolean encrypted = password != null && !password.isEmpty();
        byte[] salt = encrypted ? CryptoUtils.generateSalt() : null;

        List<FileEntry> entries = new ArrayList<>();
        List<byte[]> dataBlocks = new ArrayList<>();
        long offset = 0;
        ArchiveSummary summary = new ArchiveSummary();
        summary.encrypted = encrypted;

        for (String path : filePaths) {
            byte[] raw = Files.readAllBytes(Paths.get(path));
            String checksum = CryptoUtils.sha256Checksum(raw);

            String algo;
            byte[] compressed;
            if (useTrialSelection) {
                AdaptiveEngine.TrialResult trial = AdaptiveEngine.selectBestByTrial(path, raw);
                algo = trial.algorithm;
                compressed = trial.output;
            } else {
                algo = AdaptiveEngine.selectAlgorithm(path, raw);
                compressed = AdaptiveEngine.compressWith(algo, raw);
            }

            byte[] block = compressed;
            if (encrypted) {
                block = CryptoUtils.encrypt(compressed, password, salt);
            }

            String name = Paths.get(path).getFileName().toString();

            FileEntry entry = new FileEntry();
            entry.name = name;
            entry.algorithm = algo;
            entry.originalSize = raw.length;
            entry.storedSize = block.length;
            entry.checksum = checksum;
            entry.offset = offset;
            entry.length = block.length;
            entries.add(entry);

            dataBlocks.add(block);
            offset += block.length;

            FileSummary fs = new FileSummary();
            fs.name = name;
            fs.algorithm = algo;
            fs.originalSize = raw.length;
            fs.compressedSize = compressed.length;
            fs.storedSize = block.length;
            fs.ratio = raw.length > 0 ? Math.round((1 - (double) compressed.length / raw.length) * 10000) / 100.0 : 0.0;
            summary.files.add(fs);

            summary.totalOriginal += raw.length;
            summary.totalStored += block.length;
        }

        String metadata = buildMetadata(encrypted, salt, entries);
        byte[] metadataBytes = metadata.getBytes(StandardCharsets.UTF_8);

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(outputPath)))) {
            out.write(MAGIC);
            out.writeInt(metadataBytes.length);
            out.write(metadataBytes);
            for (byte[] block : dataBlocks) {
                out.write(block);
            }
        }

        summary.overallRatio = summary.totalOriginal > 0
                ? Math.round((1 - (double) summary.totalStored / summary.totalOriginal) * 10000) / 100.0
                : 0.0;
        summary.outputPath = outputPath;
        return summary;
    }

    private static String buildMetadata(boolean encrypted, byte[] salt, List<FileEntry> entries) {
        StringBuilder sb = new StringBuilder();
        sb.append("ENCRYPTED=").append(encrypted).append("\n");
        sb.append("SALT=").append(salt != null ? CryptoUtils.bytesToHex(salt) : "NONE").append("\n");
        sb.append("CREATED=").append(Instant.now().toString()).append("\n");
        sb.append("FILECOUNT=").append(entries.size()).append("\n");
        for (FileEntry e : entries) {
            sb.append(e.name).append("|")
              .append(e.algorithm).append("|")
              .append(e.originalSize).append("|")
              .append(e.storedSize).append("|")
              .append(e.checksum).append("|")
              .append(e.offset).append("|")
              .append(e.length).append("\n");
        }
        return sb.toString();
    }

    public static class ParsedMetadata {
        public boolean encrypted;
        public byte[] salt;
        public String created;
        public List<FileEntry> files = new ArrayList<>();
    }

    public static ParsedMetadata readMetadata(String archivePath) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(archivePath)))) {
            byte[] magic = new byte[4];
            in.readFully(magic);
            if (!new String(magic, StandardCharsets.US_ASCII).equals("DCA1")) {
                throw new IOException("Not a valid D-Compress archive (bad magic bytes).");
            }
            int metaLen = in.readInt();
            byte[] metaBytes = new byte[metaLen];
            in.readFully(metaBytes);
            return parseMetadata(new String(metaBytes, StandardCharsets.UTF_8));
        }
    }

    private static ParsedMetadata parseMetadata(String text) {
        ParsedMetadata meta = new ParsedMetadata();
        String[] lines = text.split("\n");
        int idx = 0;
        meta.encrypted = Boolean.parseBoolean(lines[idx++].split("=", 2)[1]);
        String saltStr = lines[idx++].split("=", 2)[1];
        meta.salt = saltStr.equals("NONE") ? null : CryptoUtils.hexToBytes(saltStr);
        meta.created = lines[idx++].split("=", 2)[1];
        int fileCount = Integer.parseInt(lines[idx++].split("=", 2)[1]);

        for (int i = 0; i < fileCount; i++) {
            String[] parts = lines[idx++].split("\\|");
            FileEntry e = new FileEntry();
            e.name = parts[0];
            e.algorithm = parts[1];
            e.originalSize = Long.parseLong(parts[2]);
            e.storedSize = Long.parseLong(parts[3]);
            e.checksum = parts[4];
            e.offset = Long.parseLong(parts[5]);
            e.length = Long.parseLong(parts[6]);
            meta.files.add(e);
        }
        return meta;
    }

    public static List<ExtractResult> extractArchive(String archivePath, String outputDir, String password) throws Exception {
        byte[] fullFile = Files.readAllBytes(Paths.get(archivePath));

        byte[] magic = new byte[4];
        System.arraycopy(fullFile, 0, magic, 0, 4);
        if (!new String(magic, StandardCharsets.US_ASCII).equals("DCA1")) {
            throw new IOException("Not a valid D-Compress archive (bad magic bytes).");
        }

        int metaLen = ((fullFile[4] & 0xFF) << 24) | ((fullFile[5] & 0xFF) << 16)
                | ((fullFile[6] & 0xFF) << 8) | (fullFile[7] & 0xFF);
        String metaText = new String(fullFile, 8, metaLen, StandardCharsets.UTF_8);
        ParsedMetadata metadata = parseMetadata(metaText);

        int dataStart = 8 + metaLen;

        if (metadata.encrypted && (password == null || password.isEmpty())) {
            throw new IllegalArgumentException("This archive is encrypted; a password is required.");
        }

        Files.createDirectories(Paths.get(outputDir));
        List<ExtractResult> results = new ArrayList<>();

        for (FileEntry entry : metadata.files) {
            byte[] block = new byte[(int) entry.length];
            System.arraycopy(fullFile, dataStart + (int) entry.offset, block, 0, (int) entry.length);

            byte[] compressed;
            ExtractResult result = new ExtractResult();
            result.name = entry.name;

            if (metadata.encrypted) {
                try {
                    compressed = CryptoUtils.decrypt(block, password, metadata.salt);
                } catch (Exception ex) {
                    result.status = "FAILED (wrong password?)";
                    results.add(result);
                    continue;
                }
            } else {
                compressed = block;
            }

            byte[] original = AdaptiveEngine.decompressWith(entry.algorithm, compressed);
            boolean checksumOk = CryptoUtils.verifyChecksum(original, entry.checksum);

            String outPath = Paths.get(outputDir, entry.name).toString();
            Files.write(Paths.get(outPath), original);

            result.status = checksumOk ? "OK" : "CHECKSUM MISMATCH";
            result.path = outPath;
            result.size = original.length;
            results.add(result);
        }

        return results;
    }
}
