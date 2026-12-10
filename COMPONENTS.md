# COMPONENTS.md — ランタイム部品ピニング・マニフェスト（M1準備ドラフト）

調査日: 2026-12-09。バージョン・日付はすべて実際に開いた一次/準一次ソースに基づく。
直接確認できなかった項目は「未検証」と明記した。

---

## 1. Wine

- **最新安定版: Wine 11.0**（2026-01-13、WineHQ公式アナウンス）
  - ソース: https://www.winehq.org/news/2026011301
  - ハイライト（公式）: NTSYNCサポート、**新WoW64アーキテクチャの完成**
  - 開発系は 11.23（2026-11-27）/ 12.0-rc1（2026-12-04）まで進んでいるが、ピニング対象は安定版 11.0
  - ライセンス: LGPL-2.1-or-later
- **WoW64（new wow64）の状況**
  - Wine 11.0で新WoW64が「完成」と公式に宣言された。単一のWoW64ビルドで
    32bitアプリを別途32bit Unixライブラリなしに動かせる構成が標準になった。
  - Android ARM64での実用経路は3つあり、どれも「素のWine」をそのまま使うわけではない:
    1. **x86_64 Wine を Box64 配下で丸ごと実行**（Winlator glibc方式）
    2. **ARM64EC Wine + FEX**（Winlator Bionic / GameNative方式）
    3. **ARM64 Wine + wowbox64**（Hangover方式。wowbox64.dll は Box64 v0.3.6 以降
       Box64 リポジトリからビルド可能）
  - 本プロジェクトは設計上 (1) を本線とする（DESIGN.md）。その場合 Wine 自体は
    x86_64 glibc ビルドであり、WoW64完成の恩恵は「32bit/64bit混在の扱いが
    本家ビルド構成として単純化された」点に間接的に効く。
- **他プロジェクトの Wine 入手方法（参考）**
  - Winlator（公式、brunodev85）: 現行 **Winlator 11.2**（2026-08-19）。
    クラシック glibc 版はカスタマイズ済み **Wine 9.0** ビルドを同梱
    （winlatorapp.com のリリース説明）。Bionic 系フォークはビルド時に
    `proton-9.0-arm64ec.txz` / `proton-9.0-x86_64.txz` をダウンロードする構成。
  - GameNative: 独自リポジトリ **GameNative/proton-wine** で Valve Wine ベースの
    **Proton 11.0-2** を Android 向けにビルドし、`.wcp` パッケージで配布
    （x86_64 / arm64ec 両対応、ntsync のユーザースペース実装 ntsync-android 同梱）。
    確認できた最新ビルドは **proton-11.0-2-20261110**（2026-11-10）。
    ソース: https://github.com/GameNative/proton-wine/releases
  - 示唆: 「本家 Wine 11.0 をそのまま Android で使う」配布物は存在しない。
    Android 対応には bionic/glibc 適応パッチが必須で、M1 では
    (a) 本家 11.0 ソース＋自前パッチ、(b) GameNative の proton-wine ビルドを
    参照実装として比較、の二段構えが現実的。
- **方針変更（2026-12-10、ユーザー指示「Arm64向けのやつを探してAndroid向けに」）**
  - M1 の Wine は自前ソースビルドではなく、**既存の ARM64 WoW64 ビルドを土台に
    Android 適応する**方針に変更。本家 11.0 のソースビルドは後段に回す。
  - 候補1（本命）: **xow64-wine**（ar37-rs）— Wine-WoW64 **10.12** を
    Termux aarch64 **glibc**/proot 環境向けにプリビルドした配布物。非root Android
    での実績があり、本プロジェクトの glibc rootfs 方式と一致する。
    ソース: https://github.com/ar37-rs/xow64-wine
  - **訂正（2026-12-10、INSPECTION.md 実測）**: xow64 の Wine 本体は **ARM64
    ビルドではない**。bin/wine・wineserver・ntdll.so は全て **x86-64 ELF** で、
    Box64 の下で丸ごと動く方式（Winlator クラシックと同型）。aarch64 なのは
    Termux ホスト側プレフィックスだけ。また **Box64 本体は同梱されていない**
    ため、うちの rootfs が Box64 v0.4.4（aarch64）＋ x86_64 glibc ユーザーランド
    （winex11.so 用の libX11/libXext 等、または Box64 wrapped libs）を供給する。
  - 候補1の部品供給元: **airidosas252/Wine-Builds**（xow64 がクレジットする
    WoW64 ビルド群）。
  - 候補2: **GameNative/proton-wine**（ARM64EC、Proton 11.0-2）。FEX 経路を
    採る場合の土台。ntsync-android 同梱。
  - 適応作業の実体: rootfs への配置・プレフィックス構成・DXVK/ドライバ配線・
    メモリガバナー配下への組み込み（＝本プロジェクトの自作部分）。
  - **決定（2026-12-10、ユーザー）: 2ランナー併用**。ランチャー側でゲーム毎に
    選択できる構成にする（WEmu/GameNative と同じ発想）。
    - ランナーA: **xow64-wine 10.12-staging**（WoW64 + Box64 経路）。
      資産 `xow64-wine-10.12-staging.tar.xz`（約89MB）＋ `xow64_drivers.tar.xz`
      ＋ `xow64_wine_patch.tar.xz` を取得済み。リンク先は Termux glibc 2.39 で、
      Ubuntu 24.04 の glibc 2.39 と一致するのが好材料。
    - ランナーB: **proton-wine 11.0-3 ARM64EC**（GameNative、2026-12-08 ビルド
      `proton-11.0-3-20261208`）。資産 `proton-11.0-3-arm64ec.wcp`（約94MB）
      を取得済み。ARM64EC 経路は FEX と組にする。
    - **制約（2026-12-10、INSPECTION.md 実測）**: この .wcp は **bionic ビルド**
      （インタプリタ /system/bin/linker64、RUNPATH は Termux パス固定、
      profile.json 自身が "bionic… Needs a fresh arm64ec container" と明記）。
      **glibc proot rootfs の中では動かせない**。ランナーBは GameNative 方式の
      「アプリ（bionic）側から Android リンカで起動し、rootfs はファイル置き場」
      という分離設計が前提になる。加えて libX11/libXext/libandroid-sysvshm
      （bionic）が同梱されておらず別途調達が必要。→ M1 はランナーA を先行し、
      ランナーBは分離起動の設計込みで後半に回す。

## 2. Box64

- **最新安定版: v0.4.4**（2026-08-02、GitHub リリース）
  - ソース: https://github.com/ptitSeb/box64/releases/tag/v0.4.4
    （公式ブログ box86.org の v0.4.4 告知、および Phoronix 2026-08-02 記事で裏付け）
  - 内容: box64-configurator 追加、DynaCache 既定ON、DRM保護ゲームの精度改善
  - ライセンス: MIT
- **Android 対応状況**
  - 上流に Android / Termux 向けビルドプロファイルが存在する
    （v0.2.6 時点で Android ビルド対応と Qualcomm 8Gen3 ハードウェアプロファイル追加が
    リリースノートに明記）。Android カーネル向けには CMake オプション
    `BAD_SIGNAL`（シグナル処理の修正）がある。
  - ただし上流自身が Android 版を「まだ100%動作ではない」（v0.3.2 ノート）と
    述べており、Android 実運用のビルドはコミュニティ側が担っている:
    coffincolors/box64 が本家 main のコミット単位ビルドを Winlator Glibc 向け
    WCP として配布（例: "Box64 3.1 5d941f7 for Winlator Glibc"）。
  - Winlator 11.2 は Box64 **0.4.4** を同梱しており、上流安定版＝実戦投入済み。
- **Snapdragon 8 Gen 3 に関する注意**
  - 専用ハードウェアプロファイルが上流に存在する（上記）。S24（8 Gen 3）では
    汎用 ARM64 ビルドではなく SD8Gen3 プロファイルでのビルドを前提にする。
  - 未検証: プロファイル指定の正確な CMake フラグ名は COMPILE.md 実物で要確認。

## 3. DXVK

- **最新安定版: 3.2**（2026-11-26、GitHub リリースページを直接確認）
  - ソース: https://github.com/doitsujin/dxvk/releases/tag/v3.2
  - 内容: VK_EXT_present_timing によるフレームペーシング改善（要 Wayland/Gamescope
    条件付きで、Android では実質無効と見てよい）、VRAM 退避ロジック改善
    （PR #6006、VRAM 制約環境に有利＝8GB 機に追い風）、Reflex 実装修正
  - 3.0（2026-06-25）でシェーダ変換が新コンパイラ dxbc-spirv に全面移行済み
  - ライセンス: zlib/libpng 系（リポジトリ LICENSE 準拠。本調査では LICENSE
    ファイル自体は未再読のため「要再確認」扱い）
- 備考: D3D8/9/10/11 → Vulkan。本プロジェクトの本線（One More Lawn = DX11、
  PUKEY は -dx11 起動時）はこの部品が担う。

## 4. VKD3D-Proton（D3D12 フォールバック専用）

- **最新安定版: 3.2**（2026-12-04 に GitHub でタグ/リリース。
  複数の報道が GitHub リリースノートを引用して一致。配布物
  `vkd3d-proton-3.2.tar.zst` の SHA-256 が wares.gg に記録あり）
  - ソース: https://www.wares.gg/apps/vkd3d-proton /
    https://hwbusters.com/news/vkd3d-proton-3-2-rewrites-its-shader-structurizer-so-new-dx12-games-are-likelier-to-just-work-on-linux/
  - 内容: dxil-spirv の構造化器を全面書き換え、descriptor heap が既定ON
  - ライセンス: LGPL-2.1-or-later
- 位置づけ: PUKEY（UE5）の既定経路 D3D12 用の保険。M1 の主経路には入れない
  （まず -dx11 + DXVK で検証する。DESIGN.md の方針通り）。

## 5. Mesa / Turnip

- **最新安定版 Mesa: 26.3.1**（2026-11-18、26.3.0 のバグフィックス版。
  直前ブランチの最新は 26.2.8 / 2026-11-25）
  - ソース: http://mesa3d.org/news/releases/mesa-26-3-1-is-released/ /
    https://docs.mesa3d.org/relnotes/26.3.1.html
  - ライセンス: MIT（本体。内包物により例外あり）
- **Adreno 750（Snapdragon 8 Gen 3）の Turnip 対応**
  - A750 は A7xx 世代で、**上流 Turnip で標準対応**。コミュニティビルドでも
    「Standard = Adreno 6xx/7xx（Snapdragon 8 Gen 3 以前）」が既定の選択肢
    （The412Banner/Banners-Turnip、armsx2.org のドライバ案内で確認）。
  - A710/A720/A735 等に必要なディスクリプタ hack や Gmem 強制は **A750 には不要**。
    問題が起きやすいのは A8xx（8 Elite）側で、対象外。
- **Android 向け配布形態**
  - 形式: AdrenoTools 形式 ZIP（`meta.json` + `.so`）が事実上の標準。
  - **K11MCH1/AdrenoToolsDrivers**: 最新 Turnip は **v26.0.0 R8**
    （Mesa main 26.0.0-devel ベース、Vulkan 1.4.335、base commit e9a83d530cce。
    armsx2.org の記録では 2026-01-08）。Winlator コミュニティの基準ビルド。
    ソース: http://github.com/K11MCH1/AdrenoToolsDrivers/releases/tag/v26.0.0-rc08
  - **StevenMXZ/Adreno-Tools-Drivers**: **v27.0.0-R3**（別名 v40、2026-11-23。
    Mesa main 27.0.0-devel ベース、Vulkan 1.4.368、6xx/7xx/8xx 統合）
    ソース: https://playhapticx.com/blog/turnip-drivers/
  - Winlator 11.2 は Turnip **26.2.0** を同梱。
  - **重要な注意**: 上記 ZIP は Android **bionic** リンクのドライバ。
    本プロジェクトの glibc rootfs 内プロセスにはそのままではロードできない。
    glibc 版が必要（例: Banners-Turnip の "Linux" ZIP は glibc ICD で
    glibc 2.38+ を要求）。→ 自前ビルドパイプラインで Mesa ソースから
    glibc 向け Turnip をビルドするのが本線、bionic ZIP は比較・切り分け用。
- **方針追加（2026-12-10、ユーザーが見つけた Purple Turnip を採用検討）**
  - **MrPurple666/purple-turnip**: Mesa 開発系ベースの Turnip フォーク。
    Unified ビルド（A6XX/A7XX/A8XX 統合）、Android 11+、AdrenoTools 形式
    （.adpkg）で配布。ソース: https://github.com/MrPurple666/purple-turnip/releases
  - ユーザー提示の **T24 "toasted"**（.adpkg）: Driver 26.0.0-devel、
    Vulkan 1.4.335。リリースノート上 T24 は「A8XX 主眼、A6XX/A7XX も使用可」。
  - 最新は **T-30**（26.3.0-devel、Vulkan 1.4.359）: 「A6XX/A7XX サポート修正」
    「大幅に安定化」を明記。S24（A750）では T24-toasted と T-30 の A/B が必要。
  - **アーキテクチャ上の解決**: .adpkg ドライバはホスト側アプリが AdrenoTools
    経由でロードし、ゲストはアプリが差し込む Vulkan ICD 経由で到達する
    （Winlator/GameNative と同じ方式）。つまりドライバは rootfs の glibc と
    リンクしないため、**glibc rootfs でも .adpkg ドライバが使える**。
    上記「glibc 版が必要」の注意は、ドライバをゲスト内でロードする方式に
    限った話になる。本プロジェクトはホスト側ロード方式を採るため、
    Purple Turnip を主候補に格上げ。自前 glibc ビルドはフォールバックに残す。
  - **決定（2026-12-10、ユーザー）**: 主ドライバは **T-30** に確定
    （リリース `vturnip_mrpurple_T30-toasted.adpkg`、資産
    `turnip_mrpurple_T30-toasted.adpkg.zip` 約3MB を取得済み）。
    T24-toasted は比較・フォールバック用に温存。

- **実機検証済み（2026-12-11）: 自前 glibc Turnip が本命に確定**
  - Mesa **25.2.6** を `-Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl`
    で aarch64 glibc 向けクロスビルド（`build/build-turnip.sh` +
    `build/prep-sysroot.py`）。ゲスト rootfs 内で `/dev/kgsl-3d0`
    （crw-rw-rw-、gpu_device）を直接開き、DXVK ログに
    `Found device: Turnip Adreno (TM) 750 (turnip Mesa driver 25.2.6)`。
    PUKEY が実GPU描画で言語選択の先（警告画面）まで進行。
  - Ubuntu noble の mesa-vulkan-drivers 24.0.5 同梱 freedreno は
    「Failed to detect any valid GPUs」で使用不可（KGSL 非対応＋A750 未対応）。
  - ホスト側 Purple Turnip + Vortek 中継は不要になった（フォールバックに降格）。
  - 残課題: イントロムービーが H.264 デコーダ不足で黒画面のまま
    （GStreamer プラグイン追加が必要）。DXVK 3.2 への復帰が可能になった。

## 6. glibc rootfs ベースの選択肢

- **Winlator クラシック**: Ubuntu RootFs（**Focal Fossa / 20.04**）を公式に採用
  （公式リポジトリのクレジット表記で確認:
  https://github.com/longjunyu2/winlator/tree/v7.1.4 ）
  PRoot で展開し、imagefs として APK 資産化する方式。
- **Winlator Bionic 系 / GameNative**: `imagefs.txz`（Ubuntu ベース、圧縮約40MBを
  分割ダウンロード）／GameNative は `imagefs_gamenative.txz`（glibc）と
  `imagefs_bionic.txz`（bionic）の2バリアントを持つ（DeepWiki の
  GameNative-Performance 解析で確認）。
- **Termux glibc パッケージ**（termux-pacman/glibc-packages）: Winlator-Glibc
  フォークがクレジットする部品供給源。パッケージ単位で glibc 環境を組める。
- **本プロジェクトの判断材料**:
  - Focal（glibc 2.31）は古い。glibc 版 Turnip の現行ビルドが **glibc 2.38+** を
    要求する事例（Banners-Turnip Linux ZIP）があり、ベースは新しい方が安全。
  - → M1 ベースは **Ubuntu 24.04 LTS arm64（glibc 2.39）の minbase** を推奨。
    Winlator 系の imagefs 構成（/opt/wine 配置、.winlator メタ情報など）は
    レイアウトの参考に留め、丸写しはしない。

---

## Recommended pins for M1

| 部品 | ピン | リリース日 | 入手元 | ライセンス | 備考 |
|---|---|---|---|---|---|
| Wine | **2ランナー併用**（2026-12-10決定）: A= **xow64-wine 10.12-staging**（**x86_64 Wine** を Box64 で実行） / B= **proton-wine 11.0-3 ARM64EC**（bionic、分離起動） | A: — / B: 2026-12-08 | github.com/ar37-rs/xow64-wine / github.com/GameNative/proton-wine | LGPL-2.1+ | AがM1先行。Bはbionic側起動の設計が前提。本家11.0ソースビルドは後段 |
| Box64 | **v0.4.4** | 2026-08-02 | github.com/ptitSeb/box64 | MIT | SD8Gen3プロファイルでビルド。Winlator 11.2 同梱＝実戦検証済み |
| DXVK | **2.7.1**（M1実証用。3.2は保留） | 2026-11-26（3.2） | github.com/doitsujin/dxvk | zlib系（要再確認） | 3.2はVK_KHR_load_store_op_none必須でUbuntu noble Mesa 24.0.5のLavapipeが弾く（2026-12-10実機確認、2.7.1でPUKEY言語選択画面到達）。Turnip（新しいMesa）移行時に3.2へ戻す |
| VKD3D-Proton | **3.2** | 2026-12-04 | github.com/HansKristian-Work/vkd3d-proton | LGPL-2.1+ | D3D12保険専用。M1主経路には入れない |
| Mesa (Turnip) | **Purple Turnip T-30（.adpkg）**（2026-12-10決定） | — | github.com/MrPurple666/purple-turnip | MIT（Mesa） | ホスト側AdrenoToolsロード方式。T24-toastedは比較用。フォールバック: Mesa 26.3.1 自前glibcビルド |
| rootfs | **Ubuntu 24.04 LTS arm64 minbase** | — | ubuntu.com / debootstrap | 各パッケージ準拠 | glibc 2.39。Focal(2.31)はTurnip現行ビルドの要求に不足する恐れ |

### 未検証・次の確認事項
- Box64 の SD8Gen3 プロファイル指定フラグの正確な名前（docs/COMPILE.md 実物で確認）
- DXVK の LICENSE ファイル原文（zlib 表記の最終確認）
- VKD3D-Proton 3.2 の GitHub リリースページ原文（本調査では報道経由で確認）
- Wine 11.0 に対する Android 適応パッチの具体的な差分量（GameNative/proton-wine の
  パッチセット調査が近道）
