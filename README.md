# D-Compress
### Adaptive Compression Engine with Secure File Archiving

A Java command-line tool that compresses files using an algorithm chosen
automatically based on file content (not just its extension), then
optionally encrypts the result into a single secure archive.

---

## Why "Adaptive"?

Most simple compression tools use one fixed algorithm for every file.
D-Compress instead inspects each file before compressing it:

1. **File extension** — quick hint (`.txt` vs `.bmp` vs `.jpg`)
2. **Shannon entropy** (bits/byte) — high entropy usually means the data is
   already compressed, encrypted, or random, so compressing it again is a
   waste of time and can even make it bigger.
3. **Average run length** — how often the same byte repeats consecutively.
   High run length (e.g. a simple bitmap with big blocks of one color) means
   Run-Length Encoding (RLE) will crush it; low run length with text-like
   structure favors LZ77; everything else falls back to Huffman coding.

Based on these signals, D-Compress picks one of:

| Algorithm | Best for |
|---|---|
| **RLE** (Run-Length Encoding) | Raw/uncompressed images, bitmaps, data with long repeated runs |
| **LZ77** (sliding window) | Text, source code, logs — repeated words/phrases |
| **Huffman coding** | General-purpose fallback, skewed byte-frequency data |
| **Store** (no compression) | Already-compressed formats (jpg, mp3, zip...) or high-entropy/random data |

There is also a `--trial` mode that ignores the heuristics and actually
compresses the file with every candidate algorithm, keeping whichever
produces the smallest output — slower, but guaranteed optimal among the
implemented algorithms.

## Secure Archiving

Multiple files can be packed into a single `.dcmp` archive:

- Each file is compressed with its adaptively-chosen algorithm.
- **SHA-256** checksum of the *original* file is stored, so extraction can
  verify the data wasn't corrupted or tampered with.
- Optionally, the whole archive can be **password-protected**:
  - The password is run through **PBKDF2-HMAC-SHA256** (200,000 iterations)
    with a random per-archive salt to derive a 256-bit key — the raw
    password is never used directly.
  - Each file's compressed bytes are encrypted with **AES-256 in CBC mode**
    with a random IV, using `javax.crypto` (built into the JDK, no external
    dependencies).

## Project Structure

```
dcompress-java/
├── src/com/dcompress/core/
│   ├── Huffman.java          Huffman coding compressor
│   ├── LZ77.java             LZ77 sliding-window compressor
│   ├── RLE.java              Run-length encoder
│   ├── AdaptiveEngine.java   File analysis + algorithm selection logic
│   ├── CryptoUtils.java      AES-256 encryption + SHA-256 checksums
│   └── Archive.java          .dcmp archive format (pack/unpack)
├── src/com/dcompress/cli/
│   └── Main.java             CLI entry point (compress/extract/list/benchmark + interactive menu)
├── sample_files/             Example files for testing/demo
├── bin/                      Compiled .class files
└── output/                   Generated archives go here by default
```

## Building

Requires JDK 17+ (tested on JDK 21).

```bash
javac -d bin src/com/dcompress/core/*.java src/com/dcompress/cli/*.java
```

## Usage

### Compress files into an archive
```bash
java -cp bin com.dcompress.cli.Main compress -o output/myarchive.dcmp file1.txt file2.bmp
```

With password protection:
```bash
java -cp bin com.dcompress.cli.Main compress -o output/secure.dcmp file1.txt --password "MyStrongPassword"
```

With trial mode (tries every algorithm, keeps the smallest result):
```bash
java -cp bin com.dcompress.cli.Main compress -o output/best.dcmp file1.txt --trial
```

### Extract an archive
```bash
java -cp bin com.dcompress.cli.Main extract output/myarchive.dcmp -d output/extracted
java -cp bin com.dcompress.cli.Main extract output/secure.dcmp -d output/extracted --password "MyStrongPassword"
```

### List archive contents (without extracting)
```bash
java -cp bin com.dcompress.cli.Main list output/myarchive.dcmp
```

### Benchmark a single file (compare all algorithms side-by-side)
```bash
java -cp bin com.dcompress.cli.Main benchmark sample_files/sample.txt
```

### Interactive menu
Run with no arguments for a guided menu (useful for live demos):
```bash
java -cp bin com.dcompress.cli.Main
```

## .dcmp Archive Format

```
MAGIC (4 bytes)              "DCA1"
metadata_length (4 bytes)    big-endian int
metadata (UTF-8 text)        ENCRYPTED=.., SALT=.., CREATED=.., FILECOUNT=..,
                              then one pipe-delimited line per file:
                              name|algorithm|original_size|stored_size|checksum|offset|length
[data blocks]                 concatenated compressed/encrypted bytes, in file order
```

Metadata is a simple custom text format rather than JSON/XML, kept
dependency-free so the project only needs the standard JDK — no external
libraries to install.

## Design Decisions & Trade-offs (useful for viva/presentation)

- **Why implement Huffman/LZ77/RLE from scratch instead of using
  `java.util.zip.Deflater`?** The goal of this project is to demonstrate
  understanding of compression *algorithms* (a core DSA topic), not just to
  wrap an existing library. Each algorithm is a clean, ~150-line
  implementation that can be explained line-by-line.
- **Why AES-256-CBC instead of a simpler cipher?** AES is the current
  industry-standard symmetric cipher; CBC mode with a random IV per file
  ensures identical plaintexts don't produce identical ciphertexts, and
  PBKDF2 with a high iteration count makes brute-forcing the password
  computationally expensive.
- **Known limitations** (good to mention proactively in a viva):
  - LZ77's match search is a simple O(window × match length) scan — fine for
    a college-scale project and files up to a few MB, but a production
    compressor (like real DEFLATE) would use a hash-chain or suffix
    structure for speed on large files.
  - CBC mode does not provide built-in authentication (integrity is instead
    checked via the separate SHA-256 checksum of the decompressed
    plaintext) — a production system might prefer AES-GCM for
    authenticated encryption in one step.

## Sample Results

On the bundled sample files:

| File | Type | Algorithm chosen | Compression ratio |
|---|---|---|---|
| `sample.txt` | Repetitive text | LZ77 | ~71% |
| `sample.bmp` | Uniform-run raw image | RLE | ~98% |
| `random.bin` | Random bytes | Store (no compression) | 0% (correctly skipped) |
