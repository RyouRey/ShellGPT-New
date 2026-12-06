package com.suirei.shellgpt.termux;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Inti pemasangan bootstrap Termux, tanpa ketergantungan Android (bisa diuji di JVM biasa).
 *
 * Mengekstrak ZIP bootstrap ke direktori staging dengan validasi:
 * - entri ZIP tidak boleh keluar dari staging (path traversal);
 * - symlink dari SYMLINKS.txt hanya boleh berada di staging dan menunjuk ke dalam prefix;
 * - izin file mengikuti aturan aplikasi Termux (bin/, libexec, apt helper = 0700).
 */
public final class BootstrapExtractor {

    private static final Set<PosixFilePermission> EXEC = PosixFilePermissions.fromString("rwx------");
    private static final Set<PosixFilePermission> FILE = PosixFilePermissions.fromString("rw-------");
    private static final String SYMLINKS = "SYMLINKS.txt";

    public interface Progress {
        void onEntry(int extracted);
    }

    public static final class Result {
        public final int files;
        public final int symlinks;

        Result(int files, int symlinks) {
            this.files = files;
            this.symlinks = symlinks;
        }
    }

    private BootstrapExtractor() {
    }

    /** SHA-256 heksadesimal (huruf kecil) dari seluruh isi stream. Stream tidak ditutup. */
    public static String sha256(InputStream in) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        byte[] buffer = new byte[1 << 16];
        int n;
        while ((n = in.read(buffer)) > 0) digest.update(buffer, 0, n);
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** Apakah entri harus executable, mengikuti TermuxInstaller aplikasi Termux. */
    static boolean isExecutable(String name) {
        return name.startsWith("bin/")
                || name.startsWith("libexec")
                || name.startsWith("lib/apt/apt-helper")
                || name.startsWith("lib/apt/methods")
                || name.startsWith("etc/termux/termux-bootstrap/second-stage/");
    }

    /**
     * Mengekstrak bootstrap ke {@code staging} (harus belum ada atau kosong).
     *
     * @param prefix path absolut prefix akhir, misalnya /data/data/<package>/files/usr,
     *               dipakai untuk memvalidasi symlink absolut.
     */
    public static Result extract(InputStream zip, File staging, String prefix, Progress progress) throws IOException {
        Files.createDirectories(staging.toPath());
        Path root = staging.getCanonicalFile().toPath();
        try (java.util.stream.Stream<Path> s = Files.list(root)) {
            if (s.findAny().isPresent()) throw new IOException("Direktori staging tidak kosong: " + root);
        }

        String symlinks = null;
        int files = 0;
        byte[] buffer = new byte[1 << 16];
        ZipInputStream in = new ZipInputStream(zip);
        ZipEntry entry;
        while ((entry = in.getNextEntry()) != null) {
            String name = entry.getName();
            if (name.equals(SYMLINKS)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                symlinks = out.toString(StandardCharsets.UTF_8.name());
                continue;
            }
            Path target = inside(root, name, "entri ZIP");
            if (entry.isDirectory()) {
                Files.createDirectories(target);
                continue;
            }
            Files.createDirectories(target.getParent());
            try (OutputStream out = Files.newOutputStream(target)) {
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            }
            Files.setPosixFilePermissions(target, isExecutable(name) ? EXEC : FILE);
            files++;
            if (progress != null && files % 250 == 0) progress.onEntry(files);
        }
        if (symlinks == null) throw new IOException("SYMLINKS.txt tidak ada di bootstrap");

        int links = 0;
        for (String line : symlinks.split("\n")) {
            if (line.isEmpty()) continue;
            String[] parts = line.split("←", -1);
            if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
                throw new IOException("Baris SYMLINKS.txt tidak valid: " + line);
            }
            String linkTarget = parts[0];
            Path link = inside(root, parts[1], "symlink");
            Path resolved;
            if (linkTarget.startsWith("/")) {
                if (!linkTarget.equals(prefix) && !linkTarget.startsWith(prefix + "/")) {
                    throw new IOException("Symlink menunjuk ke luar prefix: " + line);
                }
                resolved = root.resolve(linkTarget.substring(prefix.length()).replaceFirst("^/", "")).normalize();
            } else {
                resolved = link.getParent().resolve(linkTarget).normalize();
            }
            if (!resolved.startsWith(root)) throw new IOException("Symlink menunjuk ke luar prefix: " + line);
            Files.createDirectories(link.getParent());
            try {
                Files.createSymbolicLink(link, Paths.get(linkTarget));
            } catch (FileAlreadyExistsException e) {
                throw new IOException("Symlink ganda di SYMLINKS.txt: " + parts[1], e);
            }
            links++;
        }
        return new Result(files, links);
    }

    /** Path entri di dalam root; menolak path absolut, "..", dan yang keluar dari root. */
    private static Path inside(Path root, String name, String what) throws IOException {
        String relative = name.startsWith("./") ? name.substring(2) : name;
        if (relative.isEmpty() || relative.startsWith("/") || relative.contains("\\")) {
            throw new IOException("Path " + what + " tidak valid: " + name);
        }
        Path p = root.resolve(relative).normalize();
        if (!p.startsWith(root) || p.equals(root)) throw new IOException("Path " + what + " keluar dari staging: " + name);
        // Komponen induk yang sudah ada tidak boleh berupa symlink (mencegah tulis lewat symlink).
        for (Path q = p.getParent(); q != null && q.startsWith(root) && !q.equals(root); q = q.getParent()) {
            if (Files.isSymbolicLink(q)) throw new IOException("Path " + what + " melewati symlink: " + name);
        }
        return p;
    }

    /** Menghapus pohon direktori tanpa mengikuti symlink. Tidak error bila tidak ada. */
    public static void deleteTree(File dir) throws IOException {
        Path root = dir.toPath();
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) throws IOException {
                // Direktori tanpa izin baca (mis. 0000) diberi izin agar isinya bisa dihapus.
                d.toFile().setReadable(true, true);
                d.toFile().setWritable(true, true);
                d.toFile().setExecutable(true, true);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                if (e != null) throw e;
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
