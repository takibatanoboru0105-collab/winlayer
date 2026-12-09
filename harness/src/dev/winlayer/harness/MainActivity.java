package dev.winlayer.harness;

import android.app.Activity;
import android.os.Bundle;
import android.system.Os;
import android.text.method.ScrollingMovementMethod;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * WinLayer M1 harness: extracts the staged rootfs + host proot into the app
 * sandbox (where an app process may bind unix sockets, unlike adb shell),
 * then runs wineboot and a wine cmd smoke test under proot + box64.
 * All progress is logged on screen and to filesDir/last-run.log.
 */
public class MainActivity extends Activity {
    private TextView logView;
    private File logFile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        logView = new TextView(this);
        logView.setTextSize(11);
        logView.setMovementMethod(new ScrollingMovementMethod());
        setContentView(logView);
        logFile = new File(getFilesDir(), "last-run.log");
        new Thread(this::runHarness, "harness").start();
    }

    private void log(String s) {
        runOnUiThread(() -> {
            logView.append(s + "\n");
            int max = 60000;
            CharSequence t = logView.getText();
            if (t.length() > max) logView.setText(t.subSequence(t.length() - max, t.length()));
        });
        try (FileOutputStream fos = new FileOutputStream(logFile, true)) {
            fos.write((s + "\n").getBytes());
        } catch (Exception ignored) {
        }
    }

    private void runHarness() {
        try {
            File files = getFilesDir();
            File rootfs = new File(files, "rootfs");
            File hostbin = new File(files, "hostbin");
            log("filesDir=" + files);
            extractHostbin(hostbin);
            extractRootfsIfNeeded(rootfs);
            // xow64 wineserver has this tmp path compiled in; keep it present.
            mkdirs(new File(rootfs, "data/data/com.termux/files/usr/tmp"));
            mkdirs(new File(files, "tmp"));

            int rc = runWine(hostbin, rootfs, files, "wineboot", "--init");
            log("wineboot exit=" + rc);
            File driveC = new File(rootfs, "root/.wine/drive_c");
            if (driveC.isDirectory()) {
                String[] entries = driveC.list();
                log("WINEBOOT_OK drive_c entries=" + (entries == null ? 0 : entries.length));
                int rc2 = runWine(hostbin, rootfs, files, "cmd", "/c",
                        "echo WINLAYER_WINE_WORKS && ver");
                log("wine cmd exit=" + rc2);
            } else {
                log("WINEBOOT_NO_DRIVE_C");
            }
            log("HARNESS_DONE");
        } catch (Exception e) {
            log("HARNESS_ERROR " + e);
        }
    }

    private int runWine(File hostbin, File rootfs, File files, String... wineArgs) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(new File(hostbin, "proot").getAbsolutePath());
        cmd.add("-r");
        cmd.add(rootfs.getAbsolutePath());
        cmd.add("-b");
        cmd.add("/dev");
        cmd.add("-b");
        cmd.add("/proc");
        cmd.add("-b");
        cmd.add("/sys");
        cmd.add("-w");
        cmd.add("/root");
        cmd.add("/usr/bin/env");
        cmd.add("-i");
        cmd.add("HOME=/root");
        cmd.add("TMPDIR=/tmp");
        cmd.add("PATH=/opt/wine/bin:/usr/local/bin:/usr/bin:/bin");
        cmd.add("WINEPREFIX=/root/.wine");
        cmd.add("WINEARCH=win64");
        cmd.add("WINEDLLOVERRIDES=mscoree=d;mshtml=d");
        cmd.add("BOX64_LD_LIBRARY_PATH=/usr/lib/box64-x86_64-linux-gnu:/opt/wine/lib");
        cmd.add("BOX64_NOBANNER=1");
        cmd.add("/usr/local/bin/box64");
        cmd.add("/opt/wine/bin/wine");
        for (String a : wineArgs) cmd.add(a);

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(files);
        pb.redirectErrorStream(true);
        pb.environment().put("LD_LIBRARY_PATH", hostbin.getAbsolutePath());
        pb.environment().put("PROOT_LOADER", new File(hostbin, "loader").getAbsolutePath());
        pb.environment().put("PROOT_LOADER_32", new File(hostbin, "loader32").getAbsolutePath());
        pb.environment().put("PROOT_TMP_DIR", new File(files, "tmp").getAbsolutePath());
        Process p = pb.start();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = br.readLine()) != null) log(line);
        }
        return p.waitFor();
    }

    private void extractHostbin(File hostbin) throws Exception {
        String[] names = {"proot", "loader", "loader32", "libtalloc.so.2.5.0", "libandroid-shmem.so"};
        mkdirs(hostbin);
        for (String n : names) {
            File out = new File(hostbin, n);
            try (InputStream in = getAssets().open("hostbin/" + n);
                 OutputStream os = new FileOutputStream(out)) {
                copy(in, os);
            }
            out.setExecutable(true, false);
        }
        // proot links against the libtalloc.so.2 soname.
        File link = new File(hostbin, "libtalloc.so.2");
        if (!link.exists()) {
            try {
                Os.symlink(new File(hostbin, "libtalloc.so.2.5.0").getAbsolutePath(),
                        link.getAbsolutePath());
            } catch (Exception e) {
                log("symlink libtalloc failed: " + e);
            }
        }
        log("hostbin ready");
    }

    private void extractRootfsIfNeeded(File rootfs) throws Exception {
        // The asset tar contains a top-level "rootfs/" directory, so it is
        // extracted into filesDir itself. An earlier build extracted into
        // files/rootfs by mistake, producing files/rootfs/rootfs; wipe that.
        File nested = new File(rootfs, "rootfs");
        if (nested.exists()) {
            log("removing wrongly nested extraction");
            deleteRecursively(rootfs);
        }
        File marker = new File(rootfs, ".extracted-v2");
        if (marker.exists()) {
            log("rootfs already extracted");
            return;
        }
        log("extracting rootfs.tar.gz ...");
        long start = System.currentTimeMillis();
        try (InputStream in = new GZIPInputStream(getAssets().open("rootfs.tar.gz"), 1 << 16)) {
            extractTar(in, getFilesDir());
        }
        mkdirs(rootfs);
        try (FileOutputStream fos = new FileOutputStream(marker)) {
            fos.write(1);
        }
        log("rootfs extracted in " + (System.currentTimeMillis() - start) / 1000 + "s");
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists() && !isSymlink(f)) return;
        if (f.isDirectory() && !isSymlink(f)) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursively(k);
        }
        f.delete();
    }

    /** Minimal ustar reader: files, dirs, symlinks, GNU longname; hardlinks become copies when possible. */
    private void extractTar(InputStream in, File destRoot) throws Exception {
        byte[] header = new byte[512];
        String longName = null;
        int count = 0;
        while (true) {
            readFully(in, header, 0, 512);
            if (isZeroBlock(header)) break;
            String name = longName != null ? longName : cstr(header, 0, 100);
            longName = null;
            String prefix = cstr(header, 345, 155);
            if (!prefix.isEmpty() && name.length() > 0) name = prefix + "/" + name;
            long size = parseOctal(header, 124, 12);
            int mode = (int) parseOctal(header, 100, 8);
            char type = (char) header[156];
            String linkName = cstr(header, 157, 100);

            if (type == 'L') { // GNU longname
                byte[] buf = new byte[(int) size];
                readFully(in, buf, 0, buf.length);
                skipPadding(in, size);
                longName = new String(buf, "UTF-8").trim();
                continue;
            }
            if (type == 'x' || type == 'g') { // pax headers: skip payload
                skipFully(in, size);
                skipPadding(in, size);
                continue;
            }
            File out = new File(destRoot, name);
            switch (type) {
                case '5':
                    mkdirs(out);
                    skipFully(in, size);
                    break;
                case '2':
                    mkdirs(out.getParentFile());
                    deleteQuiet(out);
                    try {
                        Os.symlink(linkName, out.getAbsolutePath());
                    } catch (Exception ignored) {
                    }
                    skipFully(in, size);
                    break;
                case '1': {
                    // hardlink: copy the already-extracted target if present
                    File target = new File(destRoot, linkName);
                    mkdirs(out.getParentFile());
                    deleteQuiet(out);
                    if (target.isFile()) {
                        try (InputStream tin = new java.io.FileInputStream(target);
                             OutputStream os = new FileOutputStream(out)) {
                            copy(tin, os);
                        }
                    }
                    skipFully(in, size);
                    break;
                }
                case '3':
                case '4':
                    skipFully(in, size); // device nodes cannot be created by an app; /dev is bound from host
                    break;
                default: // '0', '\0' and anything else: regular file
                    mkdirs(out.getParentFile());
                    try (OutputStream os = new FileOutputStream(out)) {
                        long remaining = size;
                        byte[] buf = new byte[1 << 16];
                        while (remaining > 0) {
                            int r = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                            if (r < 0) throw new java.io.EOFException("tar truncated at " + name);
                            os.write(buf, 0, r);
                            remaining -= r;
                        }
                    }
                    break;
            }
            if (type != '2') {
                try {
                    Os.chmod(out.getAbsolutePath(), mode & 0777);
                } catch (Exception ignored) {
                }
            }
            if (type != '5' && type != '2') skipPadding(in, size);
            if (++count % 1000 == 0) log("  ... " + count + " entries");
        }
        log("tar entries=" + count);
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[1 << 16];
        int r;
        while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
    }

    private static void mkdirs(File f) {
        if (f != null && !f.exists()) f.mkdirs();
    }

    private static void deleteQuiet(File f) {
        try {
            if (f.exists() || isSymlink(f)) f.delete();
        } catch (Exception ignored) {
        }
    }

    private static boolean isSymlink(File f) {
        try {
            return Os.lstat(f.getAbsolutePath()).st_mode != 0
                    && (Os.lstat(f.getAbsolutePath()).st_mode & 0170000) == 0120000;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isZeroBlock(byte[] b) {
        for (byte v : b) if (v != 0) return false;
        return true;
    }

    private static String cstr(byte[] b, int off, int len) throws Exception {
        int end = off;
        while (end < off + len && b[end] != 0) end++;
        return new String(b, off, end - off, "UTF-8");
    }

    private static long parseOctal(byte[] b, int off, int len) {
        long v = 0;
        for (int i = off; i < off + len; i++) {
            byte c = b[i];
            if (c == 0 || c == ' ') {
                if (v > 0) break;
                continue;
            }
            if (c < '0' || c > '7') break;
            v = (v << 3) + (c - '0');
        }
        return v;
    }

    private static void readFully(InputStream in, byte[] buf, int off, int len) throws Exception {
        int got = 0;
        while (got < len) {
            int r = in.read(buf, off + got, len - got);
            if (r < 0) throw new java.io.EOFException("unexpected eof");
            got += r;
        }
    }

    private static void skipFully(InputStream in, long n) throws Exception {
        long left = n;
        byte[] buf = new byte[1 << 15];
        while (left > 0) {
            int r = in.read(buf, 0, (int) Math.min(buf.length, left));
            if (r < 0) throw new java.io.EOFException("unexpected eof in skip");
            left -= r;
        }
    }

    private static void skipPadding(InputStream in, long size) throws Exception {
        long pad = (512 - (size % 512)) % 512;
        skipFully(in, pad);
    }
}
