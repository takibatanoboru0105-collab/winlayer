package dev.winlayer.harness;

import android.app.Activity;
import android.graphics.Bitmap;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Bundle;
import android.system.Os;
import android.text.method.ScrollingMovementMethod;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.graphics.Canvas;
import android.graphics.Paint;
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
    static final int GUEST_W = 1280;
    static final int GUEST_H = 720;

    private TextView logView;
    private ImageView screenView;
    private LinearLayout keyboardView;
    private File logFile;
    private volatile boolean sessionAlive = true;
    private Process xvfbProcess;
    private Process wineProcess;
    private volatile XInput xinput;
    private boolean rightClickArmed;
    private boolean shiftArmed;
    private boolean ctrlArmed;
    private boolean altArmed;
    private Button shiftBtn;
    private Button ctrlBtn;
    private Button altBtn;
    private Button rightBtn;
    private long lastMoveSent;
    private GamepadView gamepadView;
    private File padStateFile;
    private int padPacket;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        screenView = new ImageView(this);
        screenView.setBackgroundColor(0xFF101010);
        screenView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        screenView.setOnTouchListener(this::onScreenTouch);
        FrameLayout stage = new FrameLayout(this);
        stage.addView(screenView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        gamepadView = new GamepadView(this);
        stage.addView(gamepadView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(stage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 3.0f));
        padStateFile = new File(getFilesDir(), "rootfs/root/.wine/drive_c/windows/temp/xinput.state");

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        Button kbBtn = barButton(bar, "⌨ キーボード");
        kbBtn.setOnClickListener(v -> keyboardView.setVisibility(
                keyboardView.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        rightBtn = barButton(bar, "右クリック");
        rightBtn.setOnClickListener(v -> {
            rightClickArmed = !rightClickArmed;
            rightBtn.setText(rightClickArmed ? "右クリック●" : "右クリック");
        });
        Button padBtn = barButton(bar, "パッド");
        padBtn.setOnClickListener(v -> gamepadView.setVisibility(
                gamepadView.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        Button logBtn = barButton(bar, "ログ");
        logBtn.setOnClickListener(v -> logView.setVisibility(
                logView.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        keyboardView = buildKeyboard();
        keyboardView.setVisibility(View.GONE);
        root.addView(keyboardView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 2.2f));

        logView = new TextView(this);
        logView.setTextSize(11);
        logView.setMovementMethod(new ScrollingMovementMethod());
        logView.setVisibility(View.GONE);
        root.addView(logView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        setContentView(root);
        logFile = new File(getFilesDir(), "last-run.log");
        logFile.delete(); // fresh log per launch; stale lines mislead debugging
        new Thread(this::runHarness, "harness").start();
    }

    private Button barButton(LinearLayout bar, String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(13);
        bar.addView(b, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        return b;
    }

    /** Touch on the guest screen -> XTEST pointer events (absolute). */
    private boolean onScreenTouch(View v, MotionEvent e) {
        XInput xi = xinput;
        if (xi == null) return true;
        float scale = Math.min((float) v.getWidth() / GUEST_W,
                (float) v.getHeight() / GUEST_H);
        float dispW = GUEST_W * scale;
        float dispH = GUEST_H * scale;
        float offX = (v.getWidth() - dispW) / 2f;
        float offY = (v.getHeight() - dispH) / 2f;
        int gx = Math.max(0, Math.min(GUEST_W - 1, (int) ((e.getX() - offX) / scale)));
        int gy = Math.max(0, Math.min(GUEST_H - 1, (int) ((e.getY() - offY) / scale)));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                log("TOUCH down guest=" + gx + "," + gy);
                xi.motion(gx, gy);
                xi.button(rightClickArmed ? 3 : 1, true);
                break;
            case MotionEvent.ACTION_MOVE: {
                long now = System.currentTimeMillis();
                if (now - lastMoveSent >= 40) {
                    lastMoveSent = now;
                    xi.motion(gx, gy);
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                xi.motion(gx, gy);
                xi.button(rightClickArmed ? 3 : 1, false);
                if (rightClickArmed) {
                    rightClickArmed = false;
                    rightBtn.setText("右クリック");
                }
                break;
            default:
                break;
        }
        return true;
    }

    private LinearLayout buildKeyboard() {
        LinearLayout kb = new LinearLayout(this);
        kb.setOrientation(LinearLayout.VERTICAL);
        kb.setBackgroundColor(0xFF202020);
        addKeyRow(kb, new String[][]{
                {"Esc", "65307"}, {"1", "49"}, {"2", "50"}, {"3", "51"}, {"4", "52"},
                {"5", "53"}, {"6", "54"}, {"7", "55"}, {"8", "56"}, {"9", "57"},
                {"0", "48"}, {"-", "45"}, {"=", "61"}, {"⌫", "65288"}});
        addKeyRow(kb, new String[][]{
                {"Tab", "65289"}, {"Q", "113"}, {"W", "119"}, {"E", "101"}, {"R", "114"},
                {"T", "116"}, {"Y", "121"}, {"U", "117"}, {"I", "105"}, {"O", "111"},
                {"P", "112"}, {"[", "91"}, {"]", "93"}, {"⏎", "65293"}});
        addKeyRow(kb, new String[][]{
                {"A", "97"}, {"S", "115"}, {"D", "100"}, {"F", "102"}, {"G", "103"},
                {"H", "104"}, {"J", "106"}, {"K", "107"}, {"L", "108"}, {";", "59"},
                {"'", "39"}, {"\\", "92"}});
        addKeyRow(kb, new String[][]{
                {"Z", "122"}, {"X", "120"}, {"C", "99"}, {"V", "118"}, {"B", "98"},
                {"N", "110"}, {"M", "109"}, {",", "44"}, {".", "46"}, {"/", "47"}});
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        shiftBtn = modButton(row, "Shift");
        shiftBtn.setOnClickListener(v -> {
            shiftArmed = !shiftArmed;
            shiftBtn.setText(shiftArmed ? "Shift●" : "Shift");
        });
        ctrlBtn = modButton(row, "Ctrl");
        ctrlBtn.setOnClickListener(v -> {
            ctrlArmed = !ctrlArmed;
            ctrlBtn.setText(ctrlArmed ? "Ctrl●" : "Ctrl");
        });
        altBtn = modButton(row, "Alt");
        altBtn.setOnClickListener(v -> {
            altArmed = !altArmed;
            altBtn.setText(altArmed ? "Alt●" : "Alt");
        });
        Button space = modButton(row, "Space");
        space.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 3.0f));
        space.setOnClickListener(v -> sendKey(0x20));
        addKeyToRow(row, "←", 0xFF51);
        addKeyToRow(row, "↑", 0xFF52);
        addKeyToRow(row, "↓", 0xFF54);
        addKeyToRow(row, "→", 0xFF53);
        kb.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        return kb;
    }

    private Button modButton(LinearLayout row, String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(11);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setPadding(2, 2, 2, 2);
        row.addView(b, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        return b;
    }

    private void addKeyRow(LinearLayout kb, String[][] keys) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (String[] k : keys) addKeyToRow(row, k[0], Integer.parseInt(k[1]));
        kb.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
    }

    private void addKeyToRow(LinearLayout row, String label, int keysym) {
        Button b = modButton(row, label);
        b.setOnClickListener(v -> sendKey(keysym));
    }

    private void sendKey(int keysym) {
        XInput xi = xinput;
        if (xi == null) return;
        xi.key(keysym, shiftArmed, ctrlArmed, altArmed);
        if (shiftArmed || ctrlArmed || altArmed) {
            shiftArmed = ctrlArmed = altArmed = false;
            shiftBtn.setText("Shift");
            ctrlBtn.setText("Ctrl");
            altBtn.setText("Alt");
        }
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
            xcmd.add("+extension");
            xcmd.add("XTEST");
            // No auth on the guest socket: without -ac the SECURITY
            // extension treats clients as untrusted and hides XTEST.
            xcmd.add("-ac");
            xvfbProcess = startLogged(xcmd, files, hostbin, "xvfb");
            File xsock = new File(rootfs, "tmp/.X11-unix/X0");
            boolean up = false;
            for (int i = 0; i < 60 && !up; i++) {
                Thread.sleep(500);
                up = xsock.exists();
            }
            log("XVFB_SOCKET=" + up);
            if (!up) return;
            try {
                xinput = XInput.connect(xsock);
                log("XINPUT_READY root=" + xinput.rootWindow
                        + " keysyms=" + xinput.keysymCount());
            } catch (Exception e) {
                log("XINPUT_ERROR " + e);
            }

            // PUKEY launch test when the game is staged, otherwise the
            // notepad desktop proof. The game arrives as pukey.tar in the
            // external files dir and is extracted into internal storage:
            // shell-pushed directory trees are hidden from the app by the
            // FUSE layer, but a single staged file (like rootfs.tar.gz)
            // is visible.
            File ext = getExternalFilesDir(null);
            String pukeyRel = "PUKEY_GODDESS_SHOT_TRICK/PUKEY_GODDESS_SHOT_TRICK"
                    + "/Binaries/Win64/PUKEY_GODDESS_SHOT_TRICK-Win64-Shipping.exe";
            File gamesDir = new File(getFilesDir(), "games");
            File pukeyExe = new File(gamesDir, pukeyRel);
            if (!pukeyExe.exists() && ext != null) {
                File staged = new File(ext, "pukey.tar");
                if (staged.exists() && staged.length() > 0) {
                    log("extracting pukey.tar (" + staged.length() + " bytes) ...");
                    long t0 = System.currentTimeMillis();
                    mkdirs(gamesDir);
                    try (InputStream in = new java.io.FileInputStream(staged)) {
                        extractTar(in, gamesDir);
                    }
                    log("pukey extracted in " + (System.currentTimeMillis() - t0) / 1000 + "s");
                }
            }
            boolean havePukey = pukeyExe.exists();
            log("PUKEY_CHECK have=" + havePukey);
            List<String> ncmd;
            if (havePukey) {
                installGst(rootfs);
                installTurnip(rootfs);
                installDxvk(rootfs);
                installDxvkStaged(rootfs);
                installXinputStaged(rootfs);
                boolean useD3d12 = installVkd3dStaged(rootfs);
                log("RENDER_PATH " + (useD3d12 ? "d3d12/vkd3d" : "d3d11/dxvk"));
                ncmd = wineCmd(hostbin, rootfs,
                        "explorer", "/desktop=WL,1280x720",
                        "cmd", "/c",
                        "cd /d G:\\PUKEY_GODDESS_SHOT_TRICK\\PUKEY_GODDESS_SHOT_TRICK"
                                + "\\Binaries\\Win64 && PUKEY_GODDESS_SHOT_TRICK-Win64-Shipping.exe"
                                + (useD3d12 ? " -d3d12" : " -dx11")
                                + " -fullscreen -ResX=1280 -ResY=720");
                int at = ncmd.indexOf("/usr/local/bin/box64");
                ncmd.add(at, "DISPLAY=:0");
                ncmd.add(at, "VK_ICD_FILENAMES=/usr/share/vulkan/icd.d/freedreno_icd.aarch64.json");
                ncmd.add(at, "DXVK_LOG_LEVEL=info");
                ncmd.add(at, "VKD3D_DISABLE_EXTENSIONS=VK_EXT_descriptor_buffer");
                ncmd.add(at, "GST_PLUGIN_PATH=/usr/lib/aarch64-linux-gnu/gstreamer-1.0");
                ncmd.add(at, "GST_REGISTRY=/root/gst-registry.bin");
                ncmd.add(at, "VK_LOADER_DEBUG=all");
                ncmd.add(at, "WINEDLLOVERRIDES=mscoree=d;mshtml=d;d3d11=n,b;dxgi=n,b;d3d10core=n,b;xinput1_3=n,b;xinput1_4=n,b;xinput9_1_0=n,b;d3d12=n,b;d3d12core=n,b");
                log("PUKEY_SESSION_STARTED");
            } else {
                ncmd = wineCmd(hostbin, rootfs,
                        "explorer", "/desktop=WL,1280x720", "notepad.exe");
                ncmd.add(ncmd.indexOf("/usr/local/bin/box64"), "DISPLAY=:0");
                log("GUI_SESSION_STARTED");
            }
            wineProcess = startLogged(ncmd, files, hostbin, "wine-gui");

            File fb = new File(rootfs, "root/fb/Xvfb_screen0");
            Thread refresher = new Thread(() -> refreshLoop(fb), "fb-refresh");
            refresher.setDaemon(true);
            refresher.start();

            // Remote-verification snapshots while the session settles.
            for (int i = 0; i < 4; i++) {
                Thread.sleep(i == 0 ? 40000 : 60000);
                if (fb.exists()) {
                    File snap = new File(files, "fb" + i + ".xwd");
                    try (InputStream in = new java.io.FileInputStream(fb);
                         OutputStream os = new FileOutputStream(snap)) {
                        copy(in, os);
                    }
                    log("FB_SNAPSHOT fb" + i + " bytes=" + snap.length());
                } else {
                    log("FB_MISSING");
                }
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

    /** Copy DXVK x64 DLLs into the Wine prefix (host-side file copy). */
    private void installDxvk(File rootfs) {
        try {
            File src = new File(rootfs, "opt/dxvk/x64");
            File dst = new File(rootfs, "root/.wine/drive_c/windows/system32");
            mkdirs(dst);
            int n = 0;
            File[] dlls = src.listFiles((d, name) -> name.endsWith(".dll"));
            if (dlls != null) {
                for (File dll : dlls) {
                    try (InputStream in = new java.io.FileInputStream(dll);
                         OutputStream os = new FileOutputStream(new File(dst, dll.getName()))) {
                        copy(in, os);
                    }
                    n++;
                }
            }
            log("DXVK_INSTALLED dlls=" + n);
            // Map /games as drive G: so the game sees a normal Windows
            // path (the unix UNC path breaks UE5's engine-dir resolution
            // and its ICU data loading).
            File dosdev = new File(rootfs, "root/.wine/dosdevices");
            mkdirs(dosdev);
            File gdrive = new File(dosdev, "g:");
            if (!gdrive.exists() && !isSymlink(gdrive)) {
                Os.symlink("/games", gdrive.getAbsolutePath());
            }
            log("GDRIVE_MAPPED");
        } catch (Exception e) {
            log("DXVK_INSTALL_ERROR " + e);
        }
    }

    /** Stage a self-built Turnip (freedreno/KGSL) ICD from the external
     *  files dir into the guest rootfs, replacing Ubuntu's Mesa 24.0.5
     *  freedreno which cannot see the Adreno 750. */
    private void installTurnip(File rootfs) {
        try {
            File ext = getExternalFilesDir(null);
            if (ext == null) return;
            File so = new File(ext, "turnip.so");
            File json = new File(ext, "turnip.json");
            if (!so.exists()) { log("TURNIP_NOT_STAGED"); return; }
            File dstSo = new File(rootfs,
                    "usr/lib/aarch64-linux-gnu/libvulkan_freedreno.so");
            try (InputStream in = new java.io.FileInputStream(so);
                 OutputStream os = new FileOutputStream(dstSo)) {
                copy(in, os);
            }
            if (json.exists()) {
                File dstJson = new File(rootfs,
                        "usr/share/vulkan/icd.d/freedreno_icd.aarch64.json");
                try (InputStream in = new java.io.FileInputStream(json);
                     OutputStream os = new FileOutputStream(dstJson)) {
                    copy(in, os);
                }
            }
            log("TURNIP_INSTALLED bytes=" + so.length());
        } catch (Exception e) {
            log("TURNIP_INSTALL_ERROR " + e);
        }
    }

    /** Stage selected GStreamer libs/plugins (ext/gst.tar) into the
     *  guest rootfs so winegstreamer can decode the intro movie
     *  (H.264 via openh264, AAC via faad; Box64 wraps gst libs natively). */
    private void installGst(File rootfs) {
        try {
            File ext = getExternalFilesDir(null);
            if (ext == null) return;
            File staged = new File(ext, "gst.tar");
            if (!staged.exists()) { log("GST_NOT_STAGED"); return; }
            File marker = new File(rootfs, ".gst-staged");
            String want = String.valueOf(staged.length());
            if (marker.exists()) {
                String have = new String(java.nio.file.Files.readAllBytes(
                        marker.toPath()), "UTF-8").trim();
                if (want.equals(have)) { log("GST_ALREADY_INSTALLED"); return; }
            }
            try (InputStream in = new java.io.FileInputStream(staged)) {
                extractTar(in, rootfs);
            }
            java.nio.file.Files.write(marker.toPath(), want.getBytes("UTF-8"));
            log("GST_INSTALLED bytes=" + staged.length());
        } catch (Exception e) {
            log("GST_INSTALL_ERROR " + e);
        }
    }

    /** Override DXVK DLLs in the prefix from ext/dxvk.tar when staged
     *  (e.g. DXVK 3.2 test builds). Extracted after installDxvk. */
    private void installDxvkStaged(File rootfs) {
        try {
            File ext = getExternalFilesDir(null);
            if (ext == null) return;
            File staged = new File(ext, "dxvk.tar");
            if (!staged.exists()) { log("DXVK_STAGED_NONE"); return; }
            File dst = new File(rootfs, "root/.wine/drive_c/windows/system32");
            mkdirs(dst);
            try (InputStream in = new java.io.FileInputStream(staged)) {
                extractTar(in, dst);
            }
            log("DXVK_STAGED_INSTALLED bytes=" + staged.length());
        } catch (Exception e) {
            log("DXVK_STAGED_ERROR " + e);
        }
    }

    /** Install the virtual XInput DLLs from ext/xinput.tar into the
     *  prefix system32 (xinput1_3/1_4/9_1_0, native override). */
    private void installXinputStaged(File rootfs) {
        try {
            File ext = getExternalFilesDir(null);
            if (ext == null) return;
            File staged = new File(ext, "xinput.tar");
            if (!staged.exists()) { log("XINPUT_DLL_NOT_STAGED"); return; }
            File dst = new File(rootfs, "root/.wine/drive_c/windows/system32");
            mkdirs(dst);
            try (InputStream in = new java.io.FileInputStream(staged)) {
                extractTar(in, dst);
            }
            // Neutral state file so the controller reads as connected.
            writePadState(0, 0, 0, 0, 0, 0, 0);
            log("XINPUT_DLL_INSTALLED bytes=" + staged.length());
        } catch (Exception e) {
            log("XINPUT_DLL_ERROR " + e);
        }
    }

    /** Write the 16-byte virtual controller state the XInput DLL polls. */
    synchronized void writePadState(int buttons, int lt, int rt,
                                    int lx, int ly, int rx, int ry) {
        try {
            if (padStateFile == null) return;
            mkdirs(padStateFile.getParentFile());
            java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocate(16)
                    .order(java.nio.ByteOrder.LITTLE_ENDIAN);
            bb.putInt(++padPacket);
            bb.putShort((short) buttons);
            bb.put((byte) lt); bb.put((byte) rt);
            bb.putShort((short) lx); bb.putShort((short) ly);
            bb.putShort((short) rx); bb.putShort((short) ry);
            java.nio.file.Files.write(padStateFile.toPath(), bb.array());
        } catch (Exception ignored) {
        }
    }

    /** Touch gamepad overlay feeding the virtual XInput controller. */
    class GamepadView extends View {
        // XInput button bits
        static final int DPAD_UP = 0x0001, DPAD_DOWN = 0x0002,
                DPAD_LEFT = 0x0004, DPAD_RIGHT = 0x0008,
                START = 0x0010, BACK = 0x0020, LTHUMB = 0x0040,
                RTHUMB = 0x0080, LB = 0x0100, RB = 0x0200,
                A = 0x1000, B = 0x2000, X = 0x4000, Y = 0x8000;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final java.util.Map<Integer, Integer> pointerBtn =
                new java.util.HashMap<>();
        private int leftPointer = -1, rightPointer = -1;
        private float lx, ly, rx, ry; // -1..1

        GamepadView(android.content.Context c) { super(c); }

        private float unit() { return Math.min(getWidth(), getHeight()); }
        private float[] stickL() { return new float[]{getWidth() * 0.14f, getHeight() * 0.66f}; }
        private float[] stickR() { return new float[]{getWidth() * 0.86f, getHeight() * 0.66f}; }

        // {cx, cy, r, bit or -1 for LT, -2 for RT, labelIdx}
        private Object[][] buttons() {
            float w = getWidth(), h = getHeight(), u = unit();
            float ax = w * 0.86f, ay = h * 0.34f, d = u * 0.115f, r = u * 0.062f;
            float dx = w * 0.14f, dy = h * 0.34f;
            return new Object[][]{
                {ax, ay - d, r, Y, "Y"}, {ax, ay + d, r, A, "A"},
                {ax - d, ay, r, X, "X"}, {ax + d, ay, r, B, "B"},
                {dx, dy - d, r, DPAD_UP, "▲"}, {dx, dy + d, r, DPAD_DOWN, "▼"},
                {dx - d, dy, r, DPAD_LEFT, "◀"}, {dx + d, dy, r, DPAD_RIGHT, "▶"},
                {w * 0.21f, h * 0.07f, r, LB, "LB"}, {w * 0.08f, h * 0.07f, r, -1, "LT"},
                {w * 0.79f, h * 0.07f, r, RB, "RB"}, {w * 0.92f, h * 0.07f, r, -2, "RT"},
                {w * 0.44f, h * 0.08f, r * 0.8f, BACK, "Bk"},
                {w * 0.56f, h * 0.08f, r * 0.8f, START, "St"},
                {w * 0.27f, h * 0.88f, r * 0.8f, LTHUMB, "L3"},
                {w * 0.73f, h * 0.88f, r * 0.8f, RTHUMB, "R3"},
            };
        }

        @Override protected void onDraw(Canvas cv) {
            float u = unit();
            paint.setStyle(Paint.Style.FILL);
            for (Object[] b : buttons()) {
                float cx = (Float) b[0], cy = (Float) b[1], r = (Float) b[2];
                int bit = (Integer) b[3];
                boolean on = pointerBtn.containsValue(bit);
                paint.setColor(on ? 0xAA4FC3F7 : 0x55333333);
                cv.drawCircle(cx, cy, r, paint);
                paint.setColor(0xCCFFFFFF);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(r * 0.72f);
                cv.drawText((String) b[4], cx, cy + r * 0.26f, paint);
            }
            drawStick(cv, stickL(), lx, ly, u);
            drawStick(cv, stickR(), rx, ry, u);
        }

        private void drawStick(Canvas cv, float[] c, float x, float y, float u) {
            paint.setColor(0x55333333);
            cv.drawCircle(c[0], c[1], u * 0.15f, paint);
            paint.setColor(0xAA888888);
            cv.drawCircle(c[0] + x * u * 0.09f, c[1] - y * u * 0.09f, u * 0.065f, paint);
        }

        private void pushState() {
            int buttons = 0, lt = 0, rt = 0;
            for (int bit : pointerBtn.values()) {
                if (bit == -1) lt = 255;
                else if (bit == -2) rt = 255;
                else buttons |= bit;
            }
            writePadState(buttons, lt, rt,
                    (int) (lx * 32767), (int) (ly * 32767),
                    (int) (rx * 32767), (int) (ry * 32767));
            invalidate();
        }

        private void updateStick(boolean left, float px, float py) {
            float[] c = left ? stickL() : stickR();
            float range = unit() * 0.15f;
            float dx = (px - c[0]) / range, dy = (c[1] - py) / range;
            float len = (float) Math.hypot(dx, dy);
            if (len > 1f) { dx /= len; dy /= len; }
            if (left) { lx = dx; ly = dy; } else { rx = dx; ry = dy; }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            int idx = e.getActionIndex();
            int pid = e.getPointerId(idx);
            float px = e.getX(idx), py = e.getY(idx);
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN: {
                    float[] cl = stickL(), cr = stickR();
                    float sr = unit() * 0.19f;
                    if (Math.hypot(px - cl[0], py - cl[1]) < sr && leftPointer < 0) {
                        leftPointer = pid; updateStick(true, px, py);
                    } else if (Math.hypot(px - cr[0], py - cr[1]) < sr && rightPointer < 0) {
                        rightPointer = pid; updateStick(false, px, py);
                    } else {
                        for (Object[] b : buttons()) {
                            float cx = (Float) b[0], cy = (Float) b[1], r = (Float) b[2];
                            if (Math.hypot(px - cx, py - cy) < r * 1.25f) {
                                pointerBtn.put(pid, (Integer) b[3]);
                                break;
                            }
                        }
                    }
                    pushState();
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    for (int i = 0; i < e.getPointerCount(); i++) {
                        int id = e.getPointerId(i);
                        if (id == leftPointer) updateStick(true, e.getX(i), e.getY(i));
                        if (id == rightPointer) updateStick(false, e.getX(i), e.getY(i));
                    }
                    pushState();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (pid == leftPointer) { leftPointer = -1; lx = 0; ly = 0; }
                    if (pid == rightPointer) { rightPointer = -1; rx = 0; ry = 0; }
                    pointerBtn.remove(pid);
                    pushState();
                    return true;
                }
            }
            return true;
        }
    }

    /** Install VKD3D-Proton DLLs from ext/vkd3d.tar when staged.
     *  Returns true when the D3D12 path should be used. */
    private boolean installVkd3dStaged(File rootfs) {
        try {
            File ext = getExternalFilesDir(null);
            if (ext == null) return false;
            File staged = new File(ext, "vkd3d.tar");
            if (!staged.exists()) { log("VKD3D_NOT_STAGED"); return false; }
            File dst = new File(rootfs, "root/.wine/drive_c/windows/system32");
            mkdirs(dst);
            try (InputStream in = new java.io.FileInputStream(staged)) {
                extractTar(in, dst);
            }
            log("VKD3D_INSTALLED bytes=" + staged.length());
            return true;
        } catch (Exception e) {
            log("VKD3D_ERROR " + e);
            return false;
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
                Thread.sleep(200);
            } catch (InterruptedException e) {
                return;
            } catch (Exception ignored) {
                try {
                    Thread.sleep(200);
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
        File gamesInternal = new File(getFilesDir(), "games");
        if (gamesInternal.exists()) {
            cmd.add("-b");
            cmd.add(gamesInternal.getAbsolutePath() + ":/games");
        }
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

    /**
     * Minimal X11 client speaking just enough protocol to inject pointer
     * and keyboard events into the guest Xvfb via the XTEST extension.
     * Connects to the guest's unix socket from the app process (same uid,
     * internal storage), so no extra guest helper binary is needed.
     */
    static final class XInput {
        final int rootWindow;
        private final OutputStream out;
        private final int xtestOpcode;
        private final java.util.Map<Integer, int[]> keysymToKeycode = new java.util.HashMap<>();
        private int lastX;
        private int lastY;

        private XInput(OutputStream out, int rootWindow, int xtestOpcode) {
            this.out = out;
            this.rootWindow = rootWindow;
            this.xtestOpcode = xtestOpcode;
        }

        int keysymCount() {
            return keysymToKeycode.size();
        }

        static XInput connect(File xsock) throws Exception {
            LocalSocket sock = new LocalSocket();
            sock.connect(new LocalSocketAddress(xsock.getAbsolutePath(),
                    LocalSocketAddress.Namespace.FILESYSTEM));
            InputStream in = sock.getInputStream();
            OutputStream out = sock.getOutputStream();
            // Client handshake: little-endian, protocol 11.0, no auth.
            byte[] hello = new byte[12];
            hello[0] = 'l';
            hello[2] = 11;
            out.write(hello);
            out.flush();
            byte[] head = readN(in, 8);
            if (head[0] != 1) throw new IllegalStateException("X11 handshake refused");
            int extraLen = u16(head, 6) * 4;
            byte[] setup = readN(in, extraLen);
            int vendorLen = u16(setup, 16);
            int numScreens = setup[20] & 0xff;
            int numFormats = setup[21] & 0xff;
            int minKeycode = setup[26] & 0xff;
            int maxKeycode = setup[27] & 0xff;
            int off = 32 + pad4(vendorLen) + numFormats * 8;
            if (numScreens < 1) throw new IllegalStateException("no X screens");
            int root = (int) u32(setup, off);

            // QueryExtension "XTEST" (opcode 98).
            byte[] rep = queryExtension(in, out, "XTEST");
            if ((rep[8] & 0xff) == 0) { // present is byte 8 in xQueryExtensionReply
                StringBuilder sb = new StringBuilder("XTEST absent;");
                for (String n : new String[]{"RENDER", "BIG-REQUESTS", "XInputExtension"}) {
                    byte[] r = queryExtension(in, out, n);
                    sb.append(' ').append(n).append('=').append(r[8] & 0xff)
                            .append('/').append(r[9] & 0xff);
                }
                throw new IllegalStateException(sb.toString());
            }
            int xtestOpcode = rep[9] & 0xff;

            XInput xi = new XInput(out, root, xtestOpcode);
            xi.loadKeymap(in, minKeycode, maxKeycode);
            // Drain async errors/events so the socket never backs up.
            Thread drain = new Thread(() -> {
                byte[] buf = new byte[4096];
                try {
                    while (in.read(buf) > 0) {
                        // discard
                    }
                } catch (Exception ignored) {
                }
            }, "xinput-drain");
            drain.setDaemon(true);
            drain.start();
            return xi;
        }

        private static byte[] queryExtension(InputStream in, OutputStream out, String ext)
                throws Exception {
            byte[] name = ext.getBytes("US-ASCII");
            byte[] q = new byte[8 + pad4(name.length)];
            q[0] = 98;
            put16(q, 2, q.length / 4);
            put16(q, 4, name.length);
            System.arraycopy(name, 0, q, 8, name.length);
            out.write(q);
            out.flush();
            return readReply(in);
        }

        private void loadKeymap(InputStream in, int minKeycode, int maxKeycode) throws Exception {
            // The guest Xvfb serves an empty core keymap (xkb data missing),
            // so use the standard evdev keycode table (X keycode = evdev+8),
            // which is what Xvfb/Wine assume by default.
            String rows = "1234567890-=";
            for (int i = 0; i < rows.length(); i++) {
                keysymToKeycode.put((int) rows.charAt(i), new int[]{10 + i, 0});
            }
            String qrow = "qwertyuiop[]";
            for (int i = 0; i < qrow.length(); i++) {
                keysymToKeycode.put((int) qrow.charAt(i), new int[]{24 + i, 0});
            }
            String arow = "asdfghjkl;'\\";
            for (int i = 0; i < arow.length(); i++) {
                keysymToKeycode.put((int) arow.charAt(i), new int[]{38 + i, 0});
            }
            String zrow = "zxcvbnm,./";
            for (int i = 0; i < zrow.length(); i++) {
                keysymToKeycode.put((int) zrow.charAt(i), new int[]{52 + i, 0});
            }
            keysymToKeycode.put(0xFF1B, new int[]{9, 0});   // Escape
            keysymToKeycode.put(0xFF08, new int[]{22, 0});  // BackSpace
            keysymToKeycode.put(0xFF09, new int[]{23, 0});  // Tab
            keysymToKeycode.put(0xFF0D, new int[]{36, 0});  // Return
            keysymToKeycode.put(0xFFE3, new int[]{37, 0});  // Control_L
            keysymToKeycode.put(0xFFE1, new int[]{50, 0});  // Shift_L
            keysymToKeycode.put(0xFFE9, new int[]{64, 0});  // Alt_L
            keysymToKeycode.put(0x20, new int[]{65, 0});    // space
            keysymToKeycode.put(0xFF51, new int[]{113, 0}); // Left
            keysymToKeycode.put(0xFF52, new int[]{111, 0}); // Up
            keysymToKeycode.put(0xFF53, new int[]{114, 0}); // Right
            keysymToKeycode.put(0xFF54, new int[]{116, 0}); // Down
            for (int i = 0; i < 10; i++) {
                keysymToKeycode.put(0xFFBE + i, new int[]{67 + i, 0}); // F1..F10
            }
            keysymToKeycode.put(0xFFC8, new int[]{95, 0});  // F11
            keysymToKeycode.put(0xFFC9, new int[]{96, 0});  // F12
        }

        synchronized void motion(int x, int y) {
            lastX = x;
            lastY = y;
            fakeInput(6, 0, x, y); // MotionNotify
        }

        synchronized void button(int button, boolean press) {
            fakeInput(press ? 4 : 5, button, lastX, lastY);
        }

        synchronized void key(int keysym, boolean shift, boolean ctrl, boolean alt) {
            int[] kc = keysymToKeycode.get(keysym);
            if (kc == null) return;
            boolean needShift = shift || kc[1] == 1;
            if (ctrl) fakeKey(0xFFE3, true);
            if (alt) fakeKey(0xFFE9, true);
            if (needShift) fakeKey(0xFFE1, true);
            fakeInput(2, kc[0], lastX, lastY); // KeyPress
            fakeInput(3, kc[0], lastX, lastY); // KeyRelease
            if (needShift) fakeKey(0xFFE1, false);
            if (alt) fakeKey(0xFFE9, false);
            if (ctrl) fakeKey(0xFFE3, false);
            flush();
        }

        private void fakeKey(int keysym, boolean press) {
            int[] kc = keysymToKeycode.get(keysym);
            if (kc != null) fakeInput(press ? 2 : 3, kc[0], lastX, lastY);
        }

        /** XTestFakeInput request (36 bytes, no reply). */
        private void fakeInput(int type, int detail, int x, int y) {
            byte[] r = new byte[36];
            r[0] = (byte) xtestOpcode;
            r[1] = 2; // FakeInput
            put16(r, 2, 9);
            r[4] = (byte) type;
            r[5] = (byte) detail;
            // time (8..11) = 0 = CurrentTime
            put32(r, 12, rootWindow);
            put16(r, 24, x);
            put16(r, 26, y);
            try {
                out.write(r);
                out.flush();
            } catch (Exception ignored) {
            }
        }

        private void flush() {
            try {
                out.flush();
            } catch (Exception ignored) {
            }
        }

        private static byte[] readReply(InputStream in) throws Exception {
            while (true) {
                byte[] head = readN(in, 32);
                if (head[0] == 1) {
                    int len = (int) u32(head, 4) * 4;
                    if (len > 0) readN(in, len);
                    return head;
                }
                // error (0) or event: 32-byte packets, keep waiting
            }
        }

        private static byte[] readN(InputStream in, int n) throws Exception {
            byte[] buf = new byte[n];
            int got = 0;
            while (got < n) {
                int r = in.read(buf, got, n - got);
                if (r < 0) throw new java.io.EOFException("x11 eof");
                got += r;
            }
            return buf;
        }

        private static int pad4(int n) {
            return (n + 3) & ~3;
        }

        private static int u16(byte[] b, int off) {
            return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8);
        }

        private static long u32(byte[] b, int off) {
            return (b[off] & 0xffL) | ((b[off + 1] & 0xffL) << 8)
                    | ((b[off + 2] & 0xffL) << 16) | ((b[off + 3] & 0xffL) << 24);
        }

        private static void put16(byte[] b, int off, int v) {
            b[off] = (byte) v;
            b[off + 1] = (byte) (v >> 8);
        }

        private static void put32(byte[] b, int off, int v) {
            b[off] = (byte) v;
            b[off + 1] = (byte) (v >> 8);
            b[off + 2] = (byte) (v >> 16);
            b[off + 3] = (byte) (v >> 24);
        }
    }
}
