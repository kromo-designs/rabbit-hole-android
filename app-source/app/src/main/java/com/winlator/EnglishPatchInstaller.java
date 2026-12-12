package com.winlator;

import android.content.Context;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.MultiReadOnlySeekableByteChannel;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Locale;

/**
 * Installs the Oneline English patch into the game folder from the files the player downloaded, so nobody has
 * to extract anything by hand.
 *
 * Sources it understands, found in the Download folder (and one folder below it) or inside the game folder:
 *  - .zip and .7z archives, also split ones (name.zip.001, name.7z.001, name.001 ...), however the patch is
 *    wrapped inside them and however its parts are spread over several archives;
 *  - an already-extracted copy of the patch somewhere else (a folder holding Script/CVTD, Graphic/CVTD or ipl._bp).
 *
 * Which files belong to the patch, and what they must contain, comes from assets/subahibi/englishpatch.txt
 * (path, size, MD5 for each of the 591 files - fingerprints only, built by tools/make_englishpatch_manifest.py).
 * Every file is extracted to "<name>.part", checked against its fingerprint and only then moved into place, so a
 * broken download never leaves a damaged file behind. Nothing from the patch ships with the app.
 */
public final class EnglishPatchInstaller {
    public interface Progress {
        void onProgress(int done, int total, String source);
    }

    /** One patch file the game folder should hold. */
    static final class Entry {
        final String path;
        final long size;
        final String md5;

        Entry(String path, long size, String md5) {
            this.path = path;
            this.size = size;
            this.md5 = md5;
        }
    }

    /** What the launcher shows before PLAY. */
    public static final class Status {
        public int total, installed;
        public final ArrayList<File> sources = new ArrayList<>();
        /** Archives that look like the patch but can't be opened here (RAR, password, damaged). */
        public final ArrayList<String> unreadable = new ArrayList<>();

        public boolean complete() {
            return installed == total;
        }
    }

    public static final class Result {
        public int installed, alreadyThere;
        public final ArrayList<String> problems = new ArrayList<>();
        public final ArrayList<String> stillMissing = new ArrayList<>();
    }

    private static final byte[] MAGIC_ZIP = {'P', 'K', 3, 4};
    private static final byte[] MAGIC_7Z = {'7', 'z', (byte)0xBC, (byte)0xAF, 0x27, 0x1C};
    private static final byte[] MAGIC_RAR = {'R', 'a', 'r', '!'};

    private EnglishPatchInstaller() {}

    // ---------------------------------------------------------------- manifest

    private static LinkedHashMap<String, Entry> manifest;

    /** Patch files keyed by lower-case path (the game and Android disagree about case). */
    static synchronized LinkedHashMap<String, Entry> manifest(Context context) throws IOException {
        if (manifest != null) return manifest;
        LinkedHashMap<String, Entry> map = new LinkedHashMap<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(context.getAssets().open("subahibi/englishpatch.txt")))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split(" ");
                map.put(p[0].toLowerCase(Locale.ROOT), new Entry(p[0], Long.parseLong(p[1]), p[2]));
            }
        }
        manifest = map;
        return map;
    }

    /**
     * Maps a path inside an archive or folder ("Subahibi EN v1.2/data/Script/CVTD/1-1_0710_dream") to the
     * patch file it is, or null for anything else (readmes, installers, other games).
     */
    static Entry match(LinkedHashMap<String, Entry> files, String name) {
        String n = name.replace('\\', '/').toLowerCase(Locale.ROOT);
        for (String top : new String[]{"script/cvtd/", "graphic/cvtd/"}) {
            int i = n.lastIndexOf(top);
            if (i == 0 || (i > 0 && n.charAt(i - 1) == '/')) return files.get(n.substring(i));
        }
        if (n.equals("ipl._bp") || n.endsWith("/ipl._bp")) return files.get("ipl._bp");
        return null;
    }

    // ---------------------------------------------------------------- game folder state

    /** Case-insensitive lookup, as in GamePatcher. Returns the existing file or null. */
    private static File find(File root, String rel) {
        File cur = root;
        for (String part : rel.split("/")) {
            File exact = new File(cur, part);
            if (exact.exists()) {
                cur = exact;
                continue;
            }
            String[] names = cur.list();
            File found = null;
            if (names != null) for (String n : names) if (n.equalsIgnoreCase(part)) found = new File(cur, n);
            if (found == null) return null;
            cur = found;
        }
        return cur;
    }

    /** Where a patch file goes, reusing folders that already exist under another case ("script/cvtd"). */
    private static File target(File gameDir, String rel) {
        String[] parts = rel.split("/");
        File cur = gameDir;
        for (int i = 0; i < parts.length - 1; i++) {
            File existing = find(cur, parts[i]);
            cur = existing != null ? existing : new File(cur, parts[i]);
        }
        File existing = find(cur, parts[parts.length - 1]);
        return existing != null ? existing : new File(cur, parts[parts.length - 1]);
    }

    /**
     * True if the game folder already holds this patch file. GamePatcher edits some of them in place for the
     * phone and keeps the patch's own copy as "<name>.orig", so either one counts.
     */
    private static boolean present(File gameDir, Entry e) {
        File f = find(gameDir, e.path);
        if (f == null) return false;
        File orig = new File(f.getParentFile(), f.getName() + ".orig");
        return keepExisting(orig.isFile() ? orig : f, e);
    }

    /**
     * Where a patch file is written. Once GamePatcher has changed a file, the patch's own copy lives in
     * "<name>.orig" and the file itself holds the phone version, so a damaged backup is restored in place
     * (v1.0-v1.4 could save an already-edited end3zk as its backup).
     */
    private static File destination(File gameDir, Entry e) {
        File f = target(gameDir, e.path);
        File orig = new File(f.getParentFile(), f.getName() + ".orig");
        return f.isFile() && orig.isFile() ? orig : f;
    }

    /**
     * Decides whether a file already in the game folder, at a patch file's path, should stay as it is.
     * Only called when there is no ".orig" backup beside it.
     */
    static boolean keepExisting(File existing, Entry expected) {
        // A wrong size is a broken or different file: no need to read it.
        if (existing.length() != expected.size) return false;
        // Same size: compare the content. Results are remembered per file and modification time, so only the
        // first look after the app starts (or after a file changes) reads the ~127 MB.
        String key = existing.getPath() + "@" + existing.lastModified();
        Boolean known = verified.get(key);
        if (known != null) return known;
        boolean ok = expected.md5.equals(md5(existing));
        verified.put(key, ok);
        return ok;
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, Boolean> verified = new java.util.concurrent.ConcurrentHashMap<>();

    private static String md5(File f) {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest()) hex.append(String.format(Locale.ROOT, "%02x", b));
            return hex.toString();
        }
        catch (Exception e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- finding the download

    private static byte[] head(File f, int n) {
        byte[] b = new byte[n];
        try (FileInputStream in = new FileInputStream(f)) {
            int r = in.read(b);
            return r == n ? b : null;
        }
        catch (IOException e) {
            return null;
        }
    }

    private static boolean starts(byte[] data, byte[] magic) {
        if (data == null || data.length < magic.length) return false;
        for (int i = 0; i < magic.length; i++) if (data[i] != magic[i]) return false;
        return true;
    }

    /** "name.zip.001" / "name.001" -> all parts in order; a single archive -> itself; a later part -> null. */
    static File[] parts(File f) {
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 ? name.substring(dot + 1) : "";
        if (!ext.matches("\\d{3}")) return new File[]{f};
        if (!ext.equals("001")) return null;
        String base = name.substring(0, dot);
        ArrayList<File> list = new ArrayList<>();
        for (int i = 1; ; i++) {
            File p = new File(f.getParentFile(), base + String.format(Locale.ROOT, ".%03d", i));
            if (!p.isFile()) break;
            list.add(p);
        }
        return list.toArray(new File[0]);
    }

    private static boolean looksLikePatchFolder(File dir) {
        File script = find(dir, "Script/CVTD"), graphic = find(dir, "Graphic/CVTD");
        return (script != null && script.isDirectory()) || (graphic != null && graphic.isDirectory()) || find(dir, "ipl._bp") != null;
    }

    private static void collect(File dir, File gameDir, int depth, ArrayList<File> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        Arrays.sort(files);
        for (File f : files) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) {
                if (f.equals(gameDir)) continue;
                if (looksLikePatchFolder(f)) out.add(f);
                else if (depth > 0) collect(f, gameDir, depth - 1, out);
            }
            else if (parts(f) != null) {
                byte[] h = head(f, 6);
                if (starts(h, MAGIC_ZIP) || starts(h, MAGIC_7Z) || starts(h, MAGIC_RAR)) out.add(f);
            }
        }
    }

    /** Quick look (sizes only) at what is installed and where the missing files could come from. */
    public static Status check(Context context, File gameDir, File downloads) {
        Status s = new Status();
        LinkedHashMap<String, Entry> files;
        try {
            files = manifest(context);
        }
        catch (IOException e) {
            return s;
        }
        s.total = files.size();
        for (Entry e : files.values()) if (present(gameDir, e)) s.installed++;
        if (s.complete()) return s;

        ArrayList<File> candidates = new ArrayList<>();
        collect(gameDir, gameDir, 0, candidates);
        if (downloads != null) collect(downloads, gameDir, 1, candidates);
        for (File c : candidates) {
            if (c.isDirectory()) {
                s.sources.add(c);
                continue;
            }
            int hits = countMatches(files, c);
            if (hits > 0) s.sources.add(c);
            else if (hits < 0) s.unreadable.add(c.getName() + (starts(head(c, 4), MAGIC_RAR) ? " (RAR)" : ""));
        }
        return s;
    }

    /** Number of patch files listed in an archive; -1 if it can't be read here but might be the patch. */
    private static int countMatches(LinkedHashMap<String, Entry> files, File archive) {
        File[] p = parts(archive);
        byte[] h = head(archive, 6);
        if (starts(h, MAGIC_RAR)) return looksLikePatchName(archive) ? -1 : 0;
        int n = 0;
        try (SeekableByteChannel ch = open(p)) {
            if (starts(h, MAGIC_ZIP)) {
                try (ZipFile zip = ZipFile.builder().setSeekableByteChannel(ch).get()) {
                    for (Enumeration<ZipArchiveEntry> en = zip.getEntries(); en.hasMoreElements(); ) {
                        ZipArchiveEntry z = en.nextElement();
                        if (!z.isDirectory() && match(files, z.getName()) != null) n++;
                    }
                }
            }
            else {
                try (SevenZFile sz = SevenZFile.builder().setSeekableByteChannel(ch).get()) {
                    for (SevenZArchiveEntry z : sz.getEntries()) if (!z.isDirectory() && match(files, z.getName()) != null) n++;
                }
            }
        }
        catch (Exception e) {
            return looksLikePatchName(archive) ? -1 : 0;
        }
        return n;
    }

    private static boolean looksLikePatchName(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.contains("subahibi") || n.contains("subarashiki") || n.contains("oneline") || n.contains("english");
    }

    private static SeekableByteChannel open(File[] parts) throws IOException {
        if (parts.length == 1) return Files.newByteChannel(parts[0].toPath(), StandardOpenOption.READ);
        return MultiReadOnlySeekableByteChannel.forFiles(parts);
    }

    // ---------------------------------------------------------------- installing

    /** Extracts every missing patch file from the sources {@link #check} found. Safe to run again. */
    public static Result install(Context context, File gameDir, Status status, Progress progress) {
        Result res = new Result();
        LinkedHashMap<String, Entry> files;
        try {
            files = manifest(context);
        }
        catch (IOException e) {
            res.problems.add("patch list unreadable: " + e.getMessage());
            return res;
        }
        LinkedHashMap<String, Entry> todo = new LinkedHashMap<>();
        for (java.util.Map.Entry<String, Entry> me : files.entrySet()) {
            if (present(gameDir, me.getValue())) res.alreadyThere++;
            else todo.put(me.getKey(), me.getValue());
        }
        final int total = todo.size();
        for (File src : status.sources) {
            if (todo.isEmpty()) break;
            final String label = src.getName();
            Sink sink = (name, in) -> {
                Entry e = match(todo, name);
                if (e == null) return;
                String err = write(gameDir, e, in);
                if (err == null) {
                    todo.remove(e.path.toLowerCase(Locale.ROOT));
                    res.installed++;
                    if (progress != null) progress.onProgress(res.installed, total, label);
                }
                else if (!res.problems.contains(err)) res.problems.add(err);
            };
            try {
                if (src.isDirectory()) walk(src, "", sink);
                else extract(parts(src), sink);
            }
            catch (Exception ex) {
                res.problems.add(label + ": " + ex.getMessage());
            }
        }
        for (Entry e : todo.values()) res.stillMissing.add(e.path);
        return res;
    }

    private interface Sink {
        void accept(String name, InputStream in) throws IOException;
    }

    private static void walk(File dir, String prefix, Sink sink) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String name = prefix + f.getName();
            if (f.isDirectory()) walk(f, name + "/", sink);
            else try (InputStream in = new FileInputStream(f)) {
                sink.accept(name, in);
            }
        }
    }

    private static void extract(File[] parts, Sink sink) throws IOException {
        byte[] h = head(parts[0], 6);
        try (SeekableByteChannel ch = open(parts)) {
            if (starts(h, MAGIC_ZIP)) {
                try (ZipFile zip = ZipFile.builder().setSeekableByteChannel(ch).get()) {
                    for (Enumeration<ZipArchiveEntry> en = zip.getEntries(); en.hasMoreElements(); ) {
                        ZipArchiveEntry z = en.nextElement();
                        if (z.isDirectory()) continue;
                        try (InputStream in = zip.getInputStream(z)) {
                            sink.accept(z.getName(), in);
                        }
                    }
                }
            }
            else if (starts(h, MAGIC_7Z)) {
                // Sequential reading: solid 7z archives can only be read front to back at a reasonable speed.
                try (SevenZFile sz = SevenZFile.builder().setSeekableByteChannel(ch).get()) {
                    SevenZArchiveEntry z;
                    while ((z = sz.getNextEntry()) != null) {
                        if (z.isDirectory() || !z.hasStream()) continue;
                        final SevenZFile cur = sz;
                        sink.accept(z.getName(), new InputStream() {
                            @Override public int read() throws IOException { return cur.read(); }
                            @Override public int read(byte[] b, int off, int len) throws IOException { return cur.read(b, off, len); }
                        });
                    }
                }
            }
            else throw new IOException("RAR archives can't be opened on the phone");
        }
    }

    /** Writes one patch file through "<name>.part" and checks it. Returns null on success, else a problem. */
    private static String write(File gameDir, Entry e, InputStream in) throws IOException {
        File dest = destination(gameDir, e);
        File parent = dest.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return "cannot create " + parent.getName();
        File part = new File(parent, dest.getName() + ".part");
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("MD5");
        }
        catch (Exception ex) {
            throw new IOException(ex);
        }
        long size = 0;
        byte[] buf = new byte[1 << 16];
        try (FileOutputStream out = new FileOutputStream(part)) {
            int r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
                md.update(buf, 0, r);
                size += r;
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format(Locale.ROOT, "%02x", b));
        if (size != e.size || !hex.toString().equals(e.md5)) {
            part.delete();
            return "a different version of the English patch (" + e.path + " does not match)";
        }
        if (dest.exists() && !dest.delete()) {
            part.delete();
            return "cannot replace " + e.path;
        }
        if (!part.renameTo(dest)) return "cannot write " + e.path;
        return null;
    }
}
