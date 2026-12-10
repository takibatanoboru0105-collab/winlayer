package dev.winlayer.harness;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.system.Os;
import android.text.method.ScrollingMovementMethod;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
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
    private ImageView screenView;
    private File logFile;
    private volatile boolean sessionAlive = true;
    private Process xvfbProcess;
    private Process wineProcess;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        screenView = new ImageView(this);
        screenView.setBackgroundColor(0xFF101010);
        screenView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(screenView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.2f));
        logView = new TextView(this);
        logView.setTextSize(11);
        logView.setMovementMethod(new ScrollingMovementMethod());
        root.addView(logView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        setContentView(root);
        logFile = new File(getFilesDir(), "last-run.log");
        new Thread(this::runHarness, "harness").start();
    }

    @Override
    protected void onDestroy() {
        sessionAlive = false;
        if (wineProcess != null) wineProcess.destroy();
        if (xvfbProcess != null) xvfbProcess.destroy();
        super.onDestroy();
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

            int rc = runWine(hostbin, rootfs, files, null, "wineboot", "--init");
            log("wineboot exit=" + rc);
            File driveC = new File(rootfs, "root/.wine/drive_c");
            if (driveC.isDirectory()) {
                String[] entries = driveC.list();
                log("WINEBOOT_OK drive_c entries=" + (entries == null ? 0 : entries.length));
                int rc2 = runWine(hostbin, rootfs, files, null, "cmd", "/c",
                        "echo WINLAYER_WINE_WORKS && ver");
                log("wine cmd exit=" + rc2);
                guiTest(hostbin, rootfs, files);
            } else {
                log("WINEBOOT_NO_DRIVE_C");
            }
            log("HARNESS_DONE");
        } catch (Exception e) {
            log("HARNESS_ERROR " + e);
        }
    }

    /** Visible display session: Xvfb renders the guest screen; a refresher
     *  thread decodes its framebuffer (XWD) into the ImageView so the Wine
     *  desktop is actually visible on the phone. Session runs until the
     *  activity is destroyed (20 min safety cap). */
    private void guiTest(File hostbin, File rootfs, File files) {
        try {
            mkdirs(new File(rootfs, "root/fb"));
            List<String> xcmd = prootBase(hostbin, rootfs);
            xcmd.add("/usr/bin/env");
            xcmd.add("-i");
            xcmd.add("HOME=/root");
            xcmd.add("PATH=/usr/bin:/bin");
            xcmd.add("/usr/bin/Xvfb");
            xcmd.add(":0");
            xcmd.add("-screen");
            xcmd.add("0");
            xcmd.add("1280x720x24");
            xcmd.add("-fbdir");
            xcmd.add("/root/fb");
            xcmd.add("-nolock");
            xcmd.add("-nolisten");
            xcmd.add("tcp");
            xvfbProcess = startLogged(xcmd, files, hostbin, "xvfb");
            File xsock = new File(rootfs, "tmp/.X11-unix/X0");
            boolean up = false;
            for (int i = 0; i < 60 && !up; i++) {
                Thread.sleep(500);
                up = xsock.exists();
            }
            log("XVFB_SOCKET=" + up);
            if (!up) return;

            List<String> ncmd = wineCmd(hostbin, rootfs,
                    "explorer", "/desktop=WL,1280x720", "notepad.exe");
            ncmd.add(ncmd.indexOf("/usr/local/bin/box64"), "DISPLAY=:0");
            wineProcess = startLogged(ncmd, files, hostbin, "wine-gui");
            log("GUI_SESSION_STARTED");

            File fb = new File(rootfs, "root/fb/Xvfb_screen0");
            Thread refresher = new Thread(() -> refreshLoop(fb), "fb-refresh");
            refresher.setDaemon(true);
            refresher.start();

            // Remote-verification snapshot after the desktop settles.
            Thread.sleep(40000);
            if (fb.exists()) {
                File snap = new File(files, "fb0.xwd");
                try (InputStream in = new java.io.FileInputStream(fb);
                     OutputStream os = new FileOutputStream(snap)) {
                    copy(in, os);
                }
                log("FB_SNAPSHOT bytes=" + snap.length());
            } else {
                log("FB_MISSING");
            }
            long deadline = System.currentTimeMillis() + 20 * 60 * 1000;
            while (sessionAlive && System.currentTimeMillis() < deadline) Thread.sleep(1000);
            log("GUI_SESSION_END");
        } catch (Exception e) {
            log("GUI_TEST_ERROR " + e);
        } finally {
            if (wineProcess != null) wineProcess.destroy();
            if (xvfbProcess != null) xvfbProcess.destroy();
            log("GUI_TEST_DONE");
        }
    }

    private void refreshLoop(File fb) {
        while (sessionAlive) {
            try {
                if (fb.exists() && fb.length() > 100000) {
                    Bitmap bmp = decodeXwd(fb);
                    if (bmp != null) {
                        runOnUiThread(() -> {
                            if (sessionAlive) screenView.setImageBitmap(bmp);
                        });
                    }
                }
                Thread.sleep(700);
            } catch (InterruptedException e) {
                return;
            } catch (Exception ignored) {
                try {
                    Thread.sleep(700);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }

    /** Minimal XWD (X Window Dump) decoder for Xvfb -fbdir output. */
    private static Bitmap decodeXwd(File f) throws Exception {
        byte[] d;
        try (InputStream in = new java.io.FileInputStream(f)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            copy(in, bos);
            d = bos.toByteArray();
        }
        if (d.length < 100) return null;
        java.util.function.IntFunction<Integer> u32 = off ->
                ((d[off] & 0xff) << 24) | ((d[off + 1] & 0xff) << 16)
                        | ((d[off + 2] & 0xff) << 8) | (d[off + 3] & 0xff);
        int headerSize = u32.apply(0);
        int format = u32.apply(8);
        int width = u32.apply(16);
        int height = u32.apply(20);
        int byteOrder = u32.apply(28);
        int bpp = u32.apply(44);
        int bytesPerLine = u32.apply(48);
        int redMask = u32.apply(56);
        int greenMask = u32.apply(60);
        int blueMask = u32.apply(64);
        int ncolors = u32.apply(76);
        if (format != 2 || width <= 0 || height <= 0 || width > 4096 || height > 4096) return null;
        int dataOff = headerSize + ncolors * 12;
        int bytesPerPixel = Math.max(1, bpp / 8);
        int[] px = new int[width * height];
        int rShift = Integer.numberOfTrailingZeros(redMask);
        int gShift = Integer.numberOfTrailingZeros(greenMask);
        int bShift = Integer.numberOfTrailingZeros(blueMask);
        int rMax = redMask >>> rShift;
        int gMax = greenMask >>> gShift;
        int bMax = blueMask >>> bShift;
        for (int y = 0; y < height; y++) {
            int row = dataOff + y * bytesPerLine;
            for (int x = 0; x < width; x++) {
                int off = row + x * bytesPerPixel;
                if (off + bytesPerPixel > d.length) return null;
                int v = 0;
                if (byteOrder == 1) { // MSBFirst
                    for (int i = 0; i < bytesPerPixel; i++) v = (v << 8) | (d[off + i] & 0xff);
                } else { // LSBFirst
                    for (int i = bytesPerPixel - 1; i >= 0; i--) v = (v << 8) | (d[off + i] & 0xff);
                }
                int r = ((v & redMask) >>> rShift) * 255 / Math.max(1, rMax);
                int g = ((v & greenMask) >>> gShift) * 255 / Math.max(1, gMax);
                int b = ((v & blueMask) >>> bShift) * 255 / Math.max(1, bMax);
                px[y * width + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        return Bitmap.createBitmap(px, width, height, Bitmap.Config.ARGB_8888);
    }

    private List<String> prootBase(File hostbin, File rootfs) {
        List<String> cmd = new ArrayList<>();
        cmd.add(new File(hostbin, "proot").getAbsolutePath());
        cmd.add("-0"); // fake root: Xorg only accepts -nolock as uid 0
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
        return cmd;
    }

    private Process startLogged(List<String> cmd, File files, File hostbin, String tag) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(files);
        pb.redirectErrorStream(true);
        pb.environment().put("LD_LIBRARY_PATH", hostbin.getAbsolutePath());
        pb.environment().put("PROOT_LOADER", new File(hostbin, "loader").getAbsolutePath());
        pb.environment().put("PROOT_LOADER_32", new File(hostbin, "loader32").getAbsolutePath());
        pb.environment().put("PROOT_TMP_DIR", new File(files, "tmp").getAbsolutePath());
        Process p = pb.start();
        new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) log("[" + tag + "] " + line);
            } catch (Exception ignored) {
            }
        }, "log-" + tag).start();
        return p;
    }

    private List<String> wineCmd(File hostbin, File rootfs, String... wineArgs) {
        List<String> cmd = prootBase(hostbin, rootfs);
        cmd.add("/usr/bin/env");
        cmd.add("-i");
        cmd.add("HOME=/root");
        cmd.add("TMPDIR=/tmp");
        cmd.add("PATH=/opt/wine/bin:/usr/local/bin:/usr/bin:/bin");
        cmd.add("WINEPREFIX=/root/.wine");
        cmd.add("WINEARCH=win64");
        cmd.add("WINEDLLOVERRIDES=mscoree=d;mshtml=d");
        cmd.add("BOX64_LD_LIBRARY_PATH=/usr/lib/box64-x86_64-linux-gnu:/usr/lib64:/opt/wine/lib");
        cmd.add("BOX64_NOBANNER=1");
        cmd.add("/usr/local/bin/box64");
        cmd.add("/opt/wine/bin/wine");
        for (String a : wineArgs) cmd.add(a);
        return cmd;
    }

    private int runWine(File hostbin, File rootfs, File files, String extraEnv, String... wineArgs) throws Exception {
        List<String> cmd = wineCmd(hostbin, rootfs, wineArgs);
        if (extraEnv != null) {
            // insert before the box64 path (env assignments must precede the program)
            cmd.add(cmd.indexOf("/usr/local/bin/box64"), extraEnv);
        }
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
        // The tar contains a top-level "rootfs/" directory, so it is
        // extracted into filesDir itself. An earlier build extracted into
        // files/rootfs by mistake, producing files/rootfs/rootfs; wipe that.
        File nested = new File(rootfs, "rootfs");
        if (nested.exists()) {
            log("removing wrongly nested extraction");
            deleteRecursively(rootfs);
        }
        // Preferred source: a staged tar in the app-specific external dir
        // (adb push .../Android/data/dev.winlayer.harness/files/rootfs.tar.gz),
        // so the APK itself stays small. Fall back to the bundled asset.
        File ext = getExternalFilesDir(null);
        File staged = ext != null ? new File(ext, "rootfs.tar.gz") : null;
        boolean useStaged = staged != null && staged.exists() && staged.length() > 0;
        long tarSize = useStaged ? staged.length() : -1;
        File marker = new File(rootfs, ".extracted");
        if (marker.exists() && readMarkerSize(marker) == tarSize) {
            log("rootfs already extracted");
            return;
        }
        if (rootfs.exists()) {
            log("wiping previous rootfs");
            deleteRecursively(rootfs);
        }
        log("extracting rootfs.tar.gz from " + (useStaged ? "staged file" : "assets")
                + " (" + tarSize + " bytes) ...");
        long start = System.currentTimeMillis();
        InputStream raw = useStaged
                ? new java.io.FileInputStream(staged)
                : getAssets().open("rootfs.tar.gz");
        try (InputStream in = new GZIPInputStream(raw, 1 << 16)) {
            extractTar(in, getFilesDir());
        }
        mkdirs(rootfs);
        try (FileOutputStream fos = new FileOutputStream(marker)) {
            fos.write(String.valueOf(tarSize).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        }
        log("rootfs extracted in " + (System.currentTimeMillis() - start) / 1000 + "s");
    }

    private static long readMarkerSize(File marker) {
        try {
            byte[] buf = new byte[32];
            int n;
            try (InputStream in = new java.io.FileInputStream(marker)) {
                n = in.read(buf);
            }
            if (n <= 0) return Long.MIN_VALUE;
            return Long.parseLong(new String(buf, 0, n,
                    java.nio.charset.StandardCharsets.US_ASCII).trim());
        } catch (Exception e) {
            return Long.MIN_VALUE;
        }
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
