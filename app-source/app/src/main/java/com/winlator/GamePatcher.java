package com.winlator;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;

/**
 * Applies the bundled phone patches (assets/subahibi/gamepatch.txt, built by android-port/tools/make_patch_list.py)
 * to the user's game folder: proportional English text and 1.5x font in BGI.exe, the wider dialogue box in
 * msgwndctrl._bp, and word-wrap line breaks in the English story scripts.
 *
 * Format:  "F <relative path> <original size>" followed by "P <offset> <length> <crc32 original> <crc32 patched>
 * <original XOR patched hex>" lines - checksums and differences only, no game bytes.
 * A file is only changed when its size matches and every run still holds the original bytes; files that
 * already hold every patched run are left alone. Every file is backed up once as "<name>.orig" before its
 * first patch; a file changed by an older version of the app is re-patched from that backup. Anything else
 * is reported and skipped.
 */
public final class GamePatcher {
    public static final class Result {
        public int patched, alreadyDone, missing, mismatched;
        public final ArrayList<String> problems = new ArrayList<>();
    }

    private static final class Run {
        final int offset;
        final long crcOriginal, crcPatched;
        final byte[] xor;

        Run(int offset, long crcOriginal, long crcPatched, byte[] xor) {
            this.offset = offset;
            this.crcOriginal = crcOriginal;
            this.crcPatched = crcPatched;
            this.xor = xor;
        }
    }

    private GamePatcher() {}

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte)Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    /** Case-insensitive path lookup inside the game folder ("Script/CVTD/1-1_0710_dream"). */
    private static File resolve(File root, String rel) {
        File cur = root;
        for (String part : rel.split("/")) {
            File exact = new File(cur, part);
            if (exact.exists()) {
                cur = exact;
                continue;
            }
            String[] names = cur.list();
            File found = null;
            if (names != null) {
                for (String n : names) {
                    if (n.equalsIgnoreCase(part)) {
                        found = new File(cur, n);
                        break;
                    }
                }
            }
            if (found == null) return null;
            cur = found;
        }
        return cur;
    }

    private static boolean matches(byte[] data, Run r, boolean patched) {
        if (r.offset < 0 || r.offset + r.xor.length > data.length) return false;
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(data, r.offset, r.xor.length);
        return crc.getValue() == (patched ? r.crcPatched : r.crcOriginal);
    }

    private static byte[] readAll(File f) throws IOException {
        byte[] data = new byte[(int)f.length()];
        try (FileInputStream in = new FileInputStream(f)) {
            int pos = 0, n;
            while (pos < data.length && (n = in.read(data, pos, data.length - pos)) > 0) pos += n;
            if (pos != data.length) throw new IOException("short read: " + f);
        }
        return data;
    }

    private static void writeAll(File f, byte[] data) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            // Some storage providers refuse rename-over; fall back to a direct write.
            tmp.delete();
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(data);
            }
        }
    }

    private static void applyFile(File root, String rel, long size, ArrayList<Run> runs, Result res) {
        File f = resolve(root, rel);
        if (f == null || !f.isFile()) {
            res.missing++;
            if (rel.equalsIgnoreCase("BGI.exe")) res.problems.add("BGI.exe not found");
            return;
        }
        if (f.length() != size) {
            res.mismatched++;
            res.problems.add(rel + ": unexpected file size");
            return;
        }
        try {
            byte[] data = readAll(f);
            boolean allPatched = true, allOriginal = true;
            for (Run r : runs) {
                if (!matches(data, r, true)) allPatched = false;
                if (!matches(data, r, false)) allOriginal = false;
            }
            if (allPatched) {
                res.alreadyDone++;
                return;
            }
            File backup = new File(f.getParentFile(), f.getName() + ".orig");
            if (!allOriginal) {
                // Patched by an older version of this app: rebuild from the untouched copy kept back then.
                byte[] base = backup.isFile() && backup.length() == size ? readAll(backup) : null;
                boolean baseOk = base != null;
                if (baseOk) for (Run r : runs) if (!matches(base, r, false)) { baseOk = false; break; }
                if (!baseOk) {
                    res.mismatched++;
                    res.problems.add(rel + ": different version, left unchanged");
                    return;
                }
                data = base;
            }
            else if (!backup.exists()) {
                writeAll(backup, data);   // keep the untouched file so later versions can re-patch from it
            }
            for (Run r : runs) for (int i = 0; i < r.xor.length; i++) data[r.offset + i] ^= r.xor[i];
            writeAll(f, data);
            res.patched++;
        }
        catch (IOException e) {
            res.mismatched++;
            res.problems.add(rel + ": " + e.getMessage());
        }
    }

    private static String md5(byte[] data) {
        try {
            StringBuilder sb = new StringBuilder();
            for (byte b : java.security.MessageDigest.getInstance("MD5").digest(data)) sb.append(String.format("%02x", b));
            return sb.toString();
        }
        catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] readAsset(Context context, String path) throws IOException {
        try (java.io.InputStream in = context.getAssets().open(path)) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        }
    }

    private static byte[] inflate(byte[] z, int size) throws IOException {
        java.util.zip.Inflater inf = new java.util.zip.Inflater();
        inf.setInput(z);
        byte[] out = new byte[size];
        int n = 0;
        try {
            while (n < size && !inf.finished()) {
                int k = inf.inflate(out, n, size - n);
                if (k == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                n += k;
            }
        }
        catch (java.util.zip.DataFormatException ex) {
            throw new IOException(ex.getMessage());
        }
        finally {
            inf.end();
        }
        return n == size ? out : null;
    }

    /** Replacement files (dark UI images, bigger opening poem, page buttons, shorter credits, menu scripts),
     *  rebuilt from the player's own game: assets/subahibi/delta.txt lists "<variant> <rel> <source> <size> <md5>".
     *  The source (the English patch's loose file, kept as "<name>.orig" once replaced, or the archive entry of
     *  the same name) is decoded with BgiCodec and XORed with delta/<variant>/<rel>.z; the result must match the
     *  MD5, so a different game version is reported instead of written. No game data ships with the app.
     *  Variants: "gamefiles" always; "intro" (title script keeping the opening logo and content warning) when
     *  playIntros; "unlock" (gallery and scene-replay checks that report everything as seen; the save is never
     *  touched, so turning it off shows only what was really unlocked) when unlockAll. */
    /** Variant priority when several cover the same file: base < opening intros < full-length credits < unlock-all. */
    private static int rank(String variant) {
        switch (variant) {
            case "intro": return 1;
            case "fullcredits": return 2;
            case "unlock": return 3;
            default: return 0;
        }
    }

    private static void copyFiles(Context context, File gameDir, Result res, boolean playIntros, boolean unlockAll, boolean shortCredits) {
        java.util.LinkedHashMap<String, String[]> chosen = new java.util.LinkedHashMap<>();
        try (BufferedReader list = new BufferedReader(new InputStreamReader(context.getAssets().open("subahibi/delta.txt")))) {
            String line;
            while ((line = list.readLine()) != null) {
                String[] e = line.trim().split(" ");
                if (e.length != 5) continue;
                boolean use = e[0].equals("gamefiles") || (e[0].equals("intro") && playIntros) || (e[0].equals("unlock") && unlockAll)
                    || (e[0].equals("fullcredits") && !shortCredits);
                if (!use) continue;
                String[] prev = chosen.get(e[1]);
                if (prev == null || rank(e[0]) >= rank(prev[0])) chosen.put(e[1], e);   // the more specific variant wins
            }
        }
        catch (IOException e) {
            res.problems.add("replacement list: " + e.getMessage());
            return;
        }
        java.util.HashMap<String, File> arcs = new java.util.HashMap<>();
        for (String[] e : chosen.values()) {
            String rel = e[1];
            int size = Integer.parseInt(e[3]);
            try {
                int slash = rel.lastIndexOf('/');
                String name = rel.substring(slash + 1);
                File dir = slash < 0 ? gameDir : resolve(gameDir, rel.substring(0, slash));
                if (dir == null || !dir.isDirectory()) {
                    res.problems.add(rel + ": folder missing");
                    continue;
                }
                File existing = resolve(gameDir, rel);
                File f = existing != null ? existing : new File(dir, name);
                byte[] current = f.isFile() ? readAll(f) : null;
                if (current != null && current.length == size && md5(current).equals(e[4])) {
                    res.alreadyDone++;
                    continue;
                }
                File backup = new File(f.getParentFile(), f.getName() + ".orig");
                byte[] raw;
                if (e[2].equals("loose")) {
                    raw = backup.isFile() ? readAll(backup) : current;
                    if (raw == null) {
                        res.missing++;
                        res.problems.add(rel + ": missing (is the English patch installed?)");
                        continue;
                    }
                }
                else {
                    File arc = arcs.get(e[2]);
                    if (arc == null && (arc = resolve(gameDir, e[2])) != null) arcs.put(e[2], arc);
                    raw = arc != null ? BgiCodec.arcEntry(arc, name) : null;
                    if (raw == null) {
                        res.missing++;
                        res.problems.add(rel + ": " + e[2] + " missing");
                        continue;
                    }
                }
                byte[] want = BgiCodec.decode(raw);
                // decode() hands back its input when the file isn't compressed (scripts such as end3zk). XORing that
                // array in place would also change `current`, and the backup below would keep the edited file
                // instead of the English patch's own (so full-length credits could never be rebuilt from it).
                if (want == raw) want = raw.clone();
                byte[] delta = want.length == size ? inflate(readAsset(context, "subahibi/delta/" + e[0] + "/" + rel + ".z"), size) : null;
                if (delta != null) for (int i = 0; i < size; i++) want[i] ^= delta[i];
                if (delta == null || !md5(want).equals(e[4])) {
                    res.mismatched++;
                    res.problems.add(rel + ": different game version");
                    continue;
                }
                if (current != null && !backup.exists()) writeAll(backup, current);
                writeAll(f, want);
                res.patched++;
            }
            catch (IOException | RuntimeException ex) {
                res.problems.add(rel + ": " + ex.getMessage());
            }
        }
    }

    /** Loading-screen voice clips (names in assets/subahibi/voices.txt), cut once from the player's voice
     *  archives (data040*.arc entries: a 64-byte header, then Ogg Vorbis) into <files>/voices/<name>.ogg. */
    public static File voiceDir(Context context) {
        return new File(context.getFilesDir(), "voices");
    }

    private static void extractVoices(Context context, File gameDir) {
        File out = voiceDir(context);
        ArrayList<String> want = new ArrayList<>();
        try (BufferedReader list = new BufferedReader(new InputStreamReader(context.getAssets().open("subahibi/voices.txt")))) {
            String line;
            while ((line = list.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty() && !new File(out, line + ".ogg").isFile()) want.add(line);
            }
        }
        catch (IOException e) {
            return;
        }
        if (want.isEmpty()) return;
        out.mkdirs();
        File[] arcs = gameDir.listFiles((d, n) -> n.toLowerCase().startsWith("data040") && n.toLowerCase().endsWith(".arc"));
        if (arcs == null) return;
        java.util.Arrays.sort(arcs);
        for (File arc : arcs) {
            for (java.util.Iterator<String> it = want.iterator(); it.hasNext(); ) {
                String name = it.next();
                try {
                    byte[] entry = BgiCodec.arcEntry(arc, name);
                    if (entry == null || entry.length <= 64) continue;
                    writeAll(new File(out, name + ".ogg"), java.util.Arrays.copyOfRange(entry, 64, entry.length));
                    it.remove();
                }
                catch (IOException ignored) {}
            }
            if (want.isEmpty()) break;
        }
    }

    /** Start-up speed: BGI looks for every resource as a loose file in ~8 folders before reading it from its
     *  archive. On Android's shared storage (FUSE) each miss made Wine list the whole folder to find a
     *  case-insensitive match (~200ms per image, ~30s of the start-up). Wine skips that scan in any FUSE folder
     *  holding a ".ciopfs" file (it then trusts the file system to be case-insensitive, which Android's is). */
    private static void markCaseInsensitive(File dir, int depth) {
        File marker = new File(dir, ".ciopfs");
        try {
            if (!marker.exists()) marker.createNewFile();
        }
        catch (IOException ignored) {}
        if (depth <= 0) return;
        File[] subdirs = dir.listFiles(File::isDirectory);
        if (subdirs != null) for (File sub : subdirs) markCaseInsensitive(sub, depth - 1);
    }

    public static Result apply(Context context, File gameDir, boolean playIntros, boolean unlockAll, boolean shortCredits) {
        Result res = new Result();
        markCaseInsensitive(gameDir, 3);
        copyFiles(context, gameDir, res, playIntros, unlockAll, shortCredits);
        extractVoices(context, gameDir);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(context.getAssets().open("subahibi/gamepatch.txt")))) {
            String rel = null;
            long size = 0;
            ArrayList<Run> runs = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("F ")) {
                    if (rel != null) applyFile(gameDir, rel, size, runs, res);
                    int last = line.lastIndexOf(' ');
                    rel = line.substring(2, last);
                    size = Long.parseLong(line.substring(last + 1));
                    runs = new ArrayList<>();
                }
                else if (line.startsWith("P ")) {
                    String[] p = line.split(" ");
                    runs.add(new Run(Integer.parseInt(p[1]), Long.parseLong(p[3], 16), Long.parseLong(p[4], 16), hex(p[5])));
                }
            }
            if (rel != null) applyFile(gameDir, rel, size, runs, res);
        }
        catch (IOException e) {
            res.problems.add("patch list: " + e.getMessage());
        }
        return res;
    }
}
