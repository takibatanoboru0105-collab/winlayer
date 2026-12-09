# INSPECTION.md — ランタイム部品の実物検査レポート

検査日: 2026-12-10。対象は `components/` のダウンロード済み配布物5点。
展開先は `components/inspect/`（原本は未変更）。以下はすべて実ファイルから
観測した事実のみ。

---

## 1. Purple Turnip T30（turnip/turnip_mrpurple_T30-toasted.adpkg.zip）

- 形式: 通常の ZIP（AdrenoTools ドライバパッケージ形式）。
- 中身は2ファイルのみ:
  - `meta.json`
  - `vulkan.purple.so`（展開後ディレクトリ合計 約18MB）
- meta.json の内容:
  - schemaVersion: 1
  - name: "Turnip Adreno Driver T30 (@Mr_Purple_666)"
  - packageVersion: "T30"
  - vendor: "Mesa"
  - driverVersion: **"26.3.0-T30-1.4.359"**（＝Mesa 26.3.0 系、Vulkan **1.4.359**）
  - minApi: 30（Android 11 相当）
  - libraryName: "vulkan.purple.so"
  - ※ meta.json 内に GPU 機種リストの記載はない。
- `vulkan.purple.so`: ELF 64-bit **ARM aarch64** 共有ライブラリ、SONAME は
  vulkan.purple.so、デバッグ情報付き・未ストリップ。
- NEEDED（重要）: **libhardware.so / liblog.so / libnativewindow.so /
  libsync.so / libc.so** — すべて Android **bionic** 系ライブラリ。
  glibc の .so ではない。

## 2. xow64-wine 10.12-staging（xow64/xow64-wine-10.12-staging.tar.xz）

- 形式: tar.xz。展開後 約607MB。tar 内エントリの所有者は uid/gid 10348
  （Android アプリの UID 帯。Termux 環境で作成されたことが分かる）。
- レイアウト: `xow64_wine/10.12-staging/{bin,lib,share}`
  - bin/: wine, wineserver, wineboot, winecfg, notepad, regedit 等の標準一式
    （winegcc/winebuild 等の開発ツールも含む）。**wine64 という名前の
    バイナリは無い**（単一の `wine` が WoW64 ローダ）。
  - lib/wine/: **i386-windows / x86_64-windows / x86_64-unix の3つだけ。
    aarch64-unix ディレクトリは存在しない。**
  - share/wine/: fonts, nls, wine.inf
- ELF 検査（決定的な事実）:
  - `bin/wine`: **x86-64** ELF、PIE、インタプリタ
    **`/lib64/ld-linux-x86-64.so.2`**、NEEDED は libc.so.6 のみ。
  - `bin/wineserver`: x86-64 ELF、同インタプリタ、NEEDED libc.so.6 のみ。
  - `lib/wine/x86_64-unix/ntdll.so` / `wine-preloader`: いずれも x86-64。
  - サンプル調査（先頭4000ファイル）で x86-64 ELF 790件、**aarch64 ELF は0件**。
  - → **この Wine は ARM ネイティブではなく x86_64 ビルド全体を Box64 で
    動かす前提の配布物**。「aarch64 glibc 向け」はホスト側（Termux glibc
    プレフィックス＋Box64）の話。
  - `lib/wine/x86_64-unix/winevulkan.so`: NEEDED は ntdll.so / win32u.so /
    libc.so.6 のみ（Vulkan ローダは実行時 dlopen 前提）。
  - `lib/wine/x86_64-unix/winex11.so`: NEEDED に **libX11.so.6 / libXext.so.6**
    （x86_64 版が必要）。
  - x86_64-windows の PE ファイルは 999件。

## 3. xow64_drivers（xow64/xow64_drivers.tar.xz）

- 形式: tar.xz、展開後 約195MB。
- レイアウト: `xow64_drivers/{lib,include,share}`（$HOME 直下に展開する前提。
  後述の ICD json が `/data/data/com.termux/files/home/xow64_drivers/lib/`
  を絶対パスで参照している）。
- 中身は **aarch64 ネイティブの Mesa 25.1.5 グラフィックススタック**:
  - libvulkan.so.1.3.301（Vulkan ローダ）、libgallium-25.1.5.so、
    libEGL_mesa / libGLX_mesa / libgbm、libLLVM.so.19.1
  - DRI ドライバ: **zink_dri.so / virtio_gpu_dri.so / libdril_dri.so**
  - Vulkan ICD: **libvulkan_lvp.so（Lavapipe＝ソフトウェア）** と
    **libvulkan_virtio.so（VirGL）** の2つのみ。
    **freedreno/Turnip の ICD は含まれていない。**
  - share/vulkan/icd.d/: lvp_icd.aarch64.json（api_version 1.4.311 表記）と
    virtio_icd.aarch64.json（1.3.311）。library_path は Termux のホーム
    パスをハードコード。
- → これは Turnip の代替ではなく、**VirGL/Zink/Lavapipe 経路用の
  フォールバック・スタック**。

## 4. xow64_wine_patch（xow64/xow64_wine_patch.tar.xz）

- 形式: tar.xz、展開後 約102MB。トップレベルは2エントリのみ。
- `.xow64_wine/`（約32MB）: **既製 WINEPREFIX への上書きオーバーレイ**
  - drive_c/windows/: **ib.exe + di.dll（InputBridge）**
  - drive_c/ProgramData/: GpuCaps（GPU テストアプリ一式）、EnvMapping
    （CubeMap/SphereMap デモ）等のテスト用アプリ
  - .reg ファイルは含まれていない。
- `xow64_box64/`（約70MB）: **aarch64 glibc 用サポートライブラリ集**
  - lib/aarch64-linux-gnu/ に 53 エントリ（gtk-3.0、gdk-pixbuf-2.0、
    librsvg-2.so.2、libsensors.so.5.0.0 等）、share/gstreamer-1.0/
  - 配置先は Debian/Ubuntu 系の `/usr/lib/aarch64-linux-gnu` レイアウト。
  - ※ Box64 本体のバイナリはこのパッチにも wine 本体にも**含まれていない**
    （上流フローでは Termux パッケージから別途入れる前提）。

## 5. Proton-wine 11.0-3 ARM64EC（proton-wine/proton-11.0-3-arm64ec.wcp）

- **.wcp の実形式: Zstandard 圧縮された tar**（tar.zst）。展開後
  833,751,040 バイト、メンバー 2,247 件。
- レイアウト（＝GameNative/Winlator 系ランナーパッケージの構造）:
  - `profile.json`（ランナーのメタデータ。下記）
  - `bin/`（wine, wineserver, wineboot, winecfg, notepad 等。wine と
    wine-preloader は lib/wine/aarch64-unix/ へのシンボリックリンク）
  - `lib/wine/`{**aarch64-unix / aarch64-windows / i386-windows**}
    （x86_64-windows ディレクトリは**無い**）
  - `share/wine/`（fonts, nls, wine.inf, winmd, build-commit）
  - `prefixPack.txz`（tar.xz、既製プレフィックスのテンプレート）
- profile.json の記述:
  - type: "Proton"、versionName: "11.0-3-arm64ec"
  - description 原文: "Proton 11.0-3 arm64ec **(bionic)** — stock Valve +
    runtime ntsync (kernel driver, userspace fallback) + fsync + Android
    fixes. **SDK 28 + 16KB pages. Needs a fresh arm64ec container.**"
  - wine.binPath="bin"、wine.libPath="lib"、wine.prefixPack="prefixPack.txz"
- ELF 検査（決定的な事実）:
  - `bin/wineserver`: **ARM aarch64** ELF、インタプリタ
    **`/system/bin/linker64`（Android bionic リンカ）**、
    RUNPATH **`/data/data/com.termux/files/usr/lib`**、
    NEEDED は libdl.so / libc.so（bionic 式の名前）。
  - `lib/wine/aarch64-unix/wine` 本体も aarch64 / bionic / 同 RUNPATH。
  - `lib/wine/aarch64-windows/ntdll.dll`: PE32+ Aarch64。
    aarch64-windows の DLL は 611 件、i386-windows は 1,014 件。
  - **`xtajit64.dll` が aarch64-windows に存在**（ARM64EC の x64 JIT
    エミュレーション用 DLL）。
  - `lib/wine/aarch64-unix/winex11.so` の NEEDED:
    **libandroid-sysvshm.so / libX11.so / libXext.so**（いずれも bionic 式の
    無バージョン名）＋ libm/libdl/libc。**これらの X11 系ライブラリは
    .wcp 内には含まれていない**（profile.json の files は空配列）。
  - `lib/wine/aarch64-unix/winevulkan.so`: NEEDED は ntdll.so / win32u.so /
    libdl.so / libc.so のみ。
- prefixPack.txz の中身: `.wine/` プレフィックス雛形（575 エントリ）。
  dosdevices のシンボリックリンクは **`._c:` のような AppleDouble 式
  サイドカーファイル**で表現されている（リンクを保持できない
  ファイルシステム向けの Winlator 系の慣習）。

---

## Adaptation requirements for our rootfs

実物から導かれる、Ubuntu 24.04 rootfs への適応要件:

### ランナーB（Proton ARM64EC）は glibc rootfs の中では動かない
1. バイナリのインタプリタが `/system/bin/linker64`（bionic）で、NEEDED も
   bionic 式（libc.so / libdl.so）。**proot の glibc 環境からは起動できない**
   ので、実行コンテキストは「アプリ（bionic）側プロセスから Android
   リンカ経由で起動する」形に分離する必要がある（GameNative と同方式）。
2. RUNPATH に `/data/data/com.termux/files/usr/lib` が焼き込まれている。
   対処は (a) そのパスに自アプリ用のライブラリ置き場をバインドマウント/
   シンボリックリンクで用意する、(b) patchelf で RUNPATH を自アプリの
   パスに書き換える、のいずれかが必要。
3. winex11.so が必要とする **libX11.so / libXext.so /
   libandroid-sysvshm.so（bionic 版）は別途調達**が必要（.wcp に無い）。
   Termux X11 系パッケージ相当の aarch64 bionic ライブラリを同梱する。
4. prefixPack.txz は `._` サイドカーからシンボリックリンク
   （dosdevices/c: 等）を復元しながら展開する専用処理が要る。
5. profile.json の注意書き通り、**16KB ページ対応と SDK 28 前提**、
   プレフィックスは arm64ec 専用に新規作成する（x86 系と共有しない）。

### ランナーA（xow64 Wine）は「x86_64 一式＋Box64」が要件
6. Wine 本体が x86_64 ELF（インタプリタ /lib64/ld-linux-x86-64.so.2）。
   rootfs 側に必要なのは:
   - **Box64 本体**（3つの xow64 アーカイブのどれにも含まれていない。
     COMPONENTS.md のピン通り v0.4.4 を自前ビルドして rootfs に入れる）
   - x86_64 glibc ユーザーランド（ld-linux-x86-64.so.2、libc.so.6、
     winex11.so 用の **libX11.so.6 / libXext.so.6（x86_64 版）**）。
     Box64 の wrapped libs で代替するか、実ライブラリを rootfs に
     配置するかは要選択。
7. `xow64_box64/lib/aarch64-linux-gnu/` の53ライブラリ（gtk-3、
   gstreamer、librsvg 等）は rootfs の `/usr/lib/aarch64-linux-gnu/` に
   そのまま配置する設計。
8. `xow64_wine_patch/.xow64_wine/` はランナーAのプレフィックスへ
   マージする（InputBridge の ib.exe/di.dll を windows/ へ、
   テストアプリを ProgramData/ へ）。
9. xow64_drivers は Turnip 経路では不要。使う場合は VirGL/Lavapipe
   フォールバック用で、ICD json の library_path（Termux ホーム絶対
   パス）を自レイアウトに書き換える必要がある。

### Turnip T30 は「ホスト側ロード」が前提条件
10. vulkan.purple.so は bionic ライブラリにリンクしているため、
    **glibc ゲストプロセスから直接 dlopen できない**。ホストアプリ側で
    AdrenoTools 方式にロードし、ゲストには ICD json
    （VK_ICD_FILENAMES / VK_DRIVER_FILES）経由で到達させる配線が必須
    （COMPONENTS.md の設計判断を実物が裏付けた）。
11. meta.json に GPU リストは無いので、A750 での動作可否は ICD の
    ロードとデバイス列挙までの実機検証で確定させる。

### 共通
12. どちらのランナーも Wine 側の Vulkan ドライバ（winevulkan.so）は
    ローダを dlopen する作りなので、実行環境の環境変数で Vulkan
    ローダ/ICD の場所を明示する（VK_ICD_FILENAMES、WINEDLLPATH、
    LD_LIBRARY_PATH 系）。rootfs ビルドスクリプトに初期値として焼く。

## Device runtime findings (2026-12-10, Galaxy S24 / adb shell)

- Rootfs runs on device via Termux proot 5.1.107 (bionic .deb + libtalloc + libandroid-shmem, PROOT_LOADER env). Use `proot -r` (this build's `-R` silently ignores the rootfs) and pass NO `-q` (breaks native exec); launch box64 explicitly as the initial program — box64's own execve interception then handles wine's nested loader exec (the bare loader-trick fails with "could not exec the wine loader" because /proc/self/exe is ld.so).
- xow64 wineserver has the Termux tmp path compiled in (`/data/data/com.termux/files/usr/tmp`, format `%s/.wine-%u`); the rootfs must contain that directory (created in the device tree).
- HARD LIMIT: the adb `shell` SELinux domain cannot bind filesystem unix sockets anywhere (verified with guest perl, with and without proot, EACCES). wineserver therefore cannot finish starting under adb shell. App processes (untrusted_app, own data dir) can — full wineboot verification must happen inside the harness app (M1-5). Verified from shell so far: box64 runs, wine starts, prefix dir is created, wineserver starts up to the bind call.
