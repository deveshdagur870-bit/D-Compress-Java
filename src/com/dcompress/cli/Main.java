package com.dcompress.cli;

import com.dcompress.core.Archive;
import com.dcompress.core.AdaptiveEngine;
import com.dcompress.core.CryptoUtils;

import java.io.Console;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * D-Compress: Adaptive Compression Engine with Secure File Archiving.
 * Command-line entry point.
 *
 * Usage:
 *   compress  -o <archive.dcmp> <file1> [file2 ...] [--password <pwd>] [--trial]
 *   extract   <archive.dcmp> -d <output_dir> [--password <pwd>]
 *   list      <archive.dcmp>
 *   benchmark <file>
 *
 * Run with no arguments for an interactive menu.
 */
public class Main {

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            runInteractiveMenu();
            return;
        }

        String command = args[0];
        switch (command) {
            case "compress":
                handleCompress(args);
                break;
            case "extract":
                handleExtract(args);
                break;
            case "list":
                handleList(args);
                break;
            case "benchmark":
                handleBenchmark(args);
                break;
            default:
                printUsage();
        }
    }

    // ---------------------------------------------------------------- compress
    private static void handleCompress(String[] args) throws Exception {
        String outputPath = null;
        String password = null;
        boolean trial = false;
        List<String> files = new ArrayList<>();

        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "-o":
                    outputPath = args[++i];
                    break;
                case "--password":
                    password = args[++i];
                    break;
                case "--trial":
                    trial = true;
                    break;
                default:
                    files.add(args[i]);
            }
        }

        if (outputPath == null || files.isEmpty()) {
            System.out.println("Usage: compress -o <archive.dcmp> <file1> [file2 ...] [--password <pwd>] [--trial]");
            return;
        }

        Archive.ArchiveSummary summary = Archive.createArchive(files, outputPath, password, trial);
        printCompressSummary(summary);
    }

    private static void printCompressSummary(Archive.ArchiveSummary summary) {
        System.out.println();
        System.out.println("=========================================================");
        System.out.println(" D-Compress -- Archive Created");
        System.out.println("=========================================================");
        System.out.printf("%-20s %-10s %-12s %-12s %-8s%n", "File", "Algorithm", "Original", "Compressed", "Ratio");
        System.out.println("---------------------------------------------------------");
        for (Archive.FileSummary f : summary.files) {
            System.out.printf("%-20s %-10s %-12d %-12d %6.2f%%%n",
                    truncate(f.name, 20), f.algorithm, f.originalSize, f.compressedSize, f.ratio);
        }
        System.out.println("---------------------------------------------------------");
        System.out.printf("Total original size : %d bytes%n", summary.totalOriginal);
        System.out.printf("Total stored size    : %d bytes%n", summary.totalStored);
        System.out.printf("Overall compression  : %.2f%%%n", summary.overallRatio);
        System.out.println("Encrypted            : " + (summary.encrypted ? "Yes (AES-256)" : "No"));
        System.out.println("Output archive        : " + summary.outputPath);
        System.out.println("=========================================================");
    }

    // ----------------------------------------------------------------- extract
    private static void handleExtract(String[] args) throws Exception {
        String archivePath = null;
        String outputDir = "output";
        String password = null;

        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "-d":
                    outputDir = args[++i];
                    break;
                case "--password":
                    password = args[++i];
                    break;
                default:
                    if (archivePath == null) archivePath = args[i];
            }
        }

        if (archivePath == null) {
            System.out.println("Usage: extract <archive.dcmp> -d <output_dir> [--password <pwd>]");
            return;
        }

        List<Archive.ExtractResult> results = Archive.extractArchive(archivePath, outputDir, password);
        System.out.println();
        System.out.println("=========================================================");
        System.out.println(" D-Compress -- Extraction Report");
        System.out.println("=========================================================");
        for (Archive.ExtractResult r : results) {
            System.out.printf("%-20s %-25s%n", truncate(r.name, 20), r.status);
        }
        System.out.println("Output directory: " + outputDir);
        System.out.println("=========================================================");
    }

    // -------------------------------------------------------------------- list
    private static void handleList(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("Usage: list <archive.dcmp>");
            return;
        }
        Archive.ParsedMetadata meta = Archive.readMetadata(args[1]);
        System.out.println();
        System.out.println("=========================================================");
        System.out.println(" D-Compress -- Archive Contents");
        System.out.println("=========================================================");
        System.out.println("Created    : " + meta.created);
        System.out.println("Encrypted  : " + (meta.encrypted ? "Yes" : "No"));
        System.out.println("File count : " + meta.files.size());
        System.out.println("---------------------------------------------------------");
        System.out.printf("%-20s %-10s %-12s %-12s%n", "Name", "Algorithm", "Original", "Stored");
        for (Archive.FileEntry e : meta.files) {
            System.out.printf("%-20s %-10s %-12d %-12d%n",
                    truncate(e.name, 20), e.algorithm, e.originalSize, e.storedSize);
        }
        System.out.println("=========================================================");
    }

    // ----------------------------------------------------------------- benchmark
    private static void handleBenchmark(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("Usage: benchmark <file>");
            return;
        }
        String path = args[1];
        byte[] data = Files.readAllBytes(Paths.get(path));

        System.out.println();
        System.out.println("=========================================================");
        System.out.println(" D-Compress -- Benchmark Report for: " + path);
        System.out.println("=========================================================");
        System.out.printf("Original size : %d bytes%n", data.length);

        AdaptiveEngine.FileAnalysis info = AdaptiveEngine.analyze(path, data);
        System.out.printf("Entropy       : %.3f bits/byte%n", info.entropy);
        System.out.printf("Avg run length: %.2f%n", info.avgRunLength);

        String chosen = AdaptiveEngine.selectAlgorithm(path, data);
        System.out.println("Adaptive engine picks: " + chosen.toUpperCase());
        System.out.println("---------------------------------------------------------");
        System.out.printf("%-12s %-12s %-10s %-10s%n", "Algorithm", "Compressed", "Ratio", "Time(ms)");

        String[] algorithms = {"huffman", "lz77", "rle", "store"};
        for (String algo : algorithms) {
            try {
                long start = System.nanoTime();
                byte[] compressed = AdaptiveEngine.compressWith(algo, data);
                long elapsedMs = (System.nanoTime() - start) / 1_000_000;
                double ratio = data.length > 0
                        ? Math.round((1 - (double) compressed.length / data.length) * 10000) / 100.0
                        : 0.0;
                String marker = algo.equals(chosen) ? "  <-- adaptive pick" : "";
                System.out.printf("%-12s %-12d %6.2f%%    %-8d%s%n",
                        algo, compressed.length, ratio, elapsedMs, marker);
            } catch (Exception e) {
                System.out.printf("%-12s FAILED (%s)%n", algo, e.getMessage());
            }
        }
        System.out.println("=========================================================");
    }

    // --------------------------------------------------------------- interactive
    private static void runInteractiveMenu() throws Exception {
        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.println();
            System.out.println("=========================================================");
            System.out.println(" D-Compress -- Adaptive Compression Engine + Secure Archiving");
            System.out.println("=========================================================");
            System.out.println("1. Compress file(s) into a new archive");
            System.out.println("2. Extract an archive");
            System.out.println("3. List archive contents");
            System.out.println("4. Benchmark a file (compare all algorithms)");
            System.out.println("5. Exit");
            System.out.print("Choose an option: ");
            String choice = scanner.nextLine().trim();

            try {
                switch (choice) {
                    case "1": {
                        System.out.print("Enter file path(s) to compress (comma-separated): ");
                        String[] paths = scanner.nextLine().split(",");
                        List<String> files = new ArrayList<>();
                        for (String p : paths) files.add(p.trim());

                        System.out.print("Output archive path (e.g. output/archive.dcmp): ");
                        String outputPath = scanner.nextLine().trim();

                        System.out.print("Encrypt with a password? (y/n): ");
                        String encChoice = scanner.nextLine().trim();
                        String password = null;
                        if (encChoice.equalsIgnoreCase("y")) {
                            password = readPassword(scanner, "Enter password: ");
                        }

                        System.out.print("Use trial mode (try all algorithms, pick smallest)? (y/n): ");
                        boolean trial = scanner.nextLine().trim().equalsIgnoreCase("y");

                        Archive.ArchiveSummary summary = Archive.createArchive(files, outputPath, password, trial);
                        printCompressSummary(summary);
                        break;
                    }
                    case "2": {
                        System.out.print("Enter archive path: ");
                        String archivePath = scanner.nextLine().trim();
                        System.out.print("Enter output directory: ");
                        String outputDir = scanner.nextLine().trim();

                        Archive.ParsedMetadata meta = Archive.readMetadata(archivePath);
                        String password = null;
                        if (meta.encrypted) {
                            password = readPassword(scanner, "Enter password: ");
                        }

                        List<Archive.ExtractResult> results = Archive.extractArchive(archivePath, outputDir, password);
                        System.out.println();
                        System.out.println("Extraction Report:");
                        for (Archive.ExtractResult r : results) {
                            System.out.printf("  %-20s %s%n", r.name, r.status);
                        }
                        break;
                    }
                    case "3": {
                        System.out.print("Enter archive path: ");
                        String archivePath = scanner.nextLine().trim();
                        handleList(new String[]{"list", archivePath});
                        break;
                    }
                    case "4": {
                        System.out.print("Enter file path: ");
                        String filePath = scanner.nextLine().trim();
                        handleBenchmark(new String[]{"benchmark", filePath});
                        break;
                    }
                    case "5":
                        System.out.println("Exiting D-Compress. Goodbye!");
                        return;
                    default:
                        System.out.println("Invalid option, try again.");
                }
            } catch (Exception e) {
                System.out.println("Error: " + e.getMessage());
            }
        }
    }

    private static String readPassword(Scanner scanner, String prompt) {
        Console console = System.console();
        if (console != null) {
            char[] pwd = console.readPassword(prompt);
            return new String(pwd);
        }
        // Fallback when no console is attached (e.g. running inside an IDE)
        System.out.print(prompt);
        return scanner.nextLine();
    }

    private static String truncate(String s, int len) {
        return s.length() > len ? s.substring(0, len - 1) + "…" : s;
    }

    private static void printUsage() {
        System.out.println("D-Compress -- Adaptive Compression Engine with Secure File Archiving");
        System.out.println();
        System.out.println("Usage:");
        System.out.println("  compress  -o <archive.dcmp> <file1> [file2 ...] [--password <pwd>] [--trial]");
        System.out.println("  extract   <archive.dcmp> -d <output_dir> [--password <pwd>]");
        System.out.println("  list      <archive.dcmp>");
        System.out.println("  benchmark <file>");
        System.out.println();
        System.out.println("Run with no arguments for an interactive menu.");
    }
}
