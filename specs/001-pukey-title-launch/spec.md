# Feature Specification: 描画スタック配線と PUKEY タイトル到達（M1 完了）

**Feature Branch**: `001-pukey-title-launch`

**Created**: 2026-12-10

**Status**: Draft

**Input**: User description: "Display stack wiring (X server + Purple Turnip Vulkan ICD) in the harness app and PUKEY -dx11 title screen launch test (M1 completion)"

**Scope source**: DESIGN.md（M1 定義）/ COMPONENTS.md（部品ピン）/ INSPECTION.md（実測済み適応要件）。本仕様はこの3文書の範囲を超えない。

## 概要

M1 の残作業。ハーネスアプリ内で既に Wine スタック全体が起動する状態
（wineboot 完了、`wine cmd` 動作確認済み）から、

1. X サーバーをハーネスアプリ内で動かし、Wine の GUI 描画が実際に画面
   （フレームバッファ）へ出ること、
2. Purple Turnip Vulkan ICD をホスト側ロード方式で配線し、Wine/DXVK から
   Adreno 750 の GPU に到達できること、
3. PUKEY GODDESS SHOT TRICK を `-dx11` で起動し、タイトル画面に到達する
   こと（＝ DESIGN.md の M1 完了条件）

を Galaxy S24 実機で検証する。

## User Scenarios & Testing *(mandatory)*

### User Story 1 - X サーバー経由で Wine GUI が描画される (Priority: P1)

開発者がハーネスアプリを起動すると、アプリ内プロセスとして X サーバー
（Xvfb）が立ち上がり、Wine の GUI アプリ（notepad 等）のウィンドウが
フレームバッファに描画される。現行ハーネスには Xvfb + notepad の実証
コード経路と rootfs 側 X スタック（Xvfb + Mesa llvmpipe）が既にあるが、
実機での描画成立は未検証。

**Why this priority**: すべての描画の土台。GPU 経路もゲーム起動もこの上に乗る。

**Independent Test**: ハーネスアプリの X 実証フローを実機で実行し、
フレームバッファのスナップショット（`root/fb/Xvfb_screen0` 相当）に
notepad のウィンドウが描画されていることを目視で確認できる。

**Acceptance Scenarios**:

1. **Given** ハーネスアプリをインストールした Galaxy S24、**When** X 実証
   フローを実行する、**Then** Xvfb が DISPLAY=:0 で応答し、notepad の
   ウィンドウがフレームバッファに描画される
2. **Given** 描画が成立した状態、**When** フローを再実行する、**Then**
   前回の残留プロセスに阻害されず同じ結果が再現する

---

### User Story 2 - Purple Turnip ICD 経由で Vulkan が GPU に到達する (Priority: P1)

開発者がハーネスアプリから Wine を起動すると、Vulkan ローダがホスト側で
ロードされた Purple Turnip T-30 ICD を列挙し、Adreno 750 が Vulkan
デバイスとして見える。現行 rootfs の ICD は Lavapipe（ソフトウェア）と
VirGL のみで、Turnip は含まれていない（INSPECTION.md 実測）。Turnip の
`.so` は bionic リンクのため、ゲスト内 dlopen ではなくホスト側ロード＋
ICD json（VK_ICD_FILENAMES / VK_DRIVER_FILES）経由の配線が必須。

**Why this priority**: -dx11（DXVK）経路の実 GPU 描画はこの配線が前提。
llvmpipe/Lavapipe のソフトウェア描画では PUKEY のタイトル到達判定が
「GPU で動いた」ことにならない。

**Independent Test**: 実機のハーネスアプリ内から Vulkan デバイス列挙を
行い、Turnip（driverVersion 26.3.0-T30 系）の物理デバイスが返ることを
ログで確認できる。

**Acceptance Scenarios**:

1. **Given** Purple Turnip T-30 の .adpkg を展開したホスト側配置、
   **When** ハーネスアプリが ICD json を指して Wine 側 Vulkan を初期化
   する、**Then** Adreno 750 が Turnip ドライバで列挙される
2. **Given** ICD が列挙できる状態、**When** Wine の Vulkan テスト
   （winevulkan 経由）を実行する、**Then** エラーなくデバイス生成まで進む

---

### User Story 3 - PUKEY が -dx11 でタイトル画面に到達する (Priority: P1)

開発者が PUKEY GODDESS SHOT TRICK を `-dx11` オプション付きで起動すると、
UE5 タイトルが DXVK 経由で描画され、タイトル画面がフレームバッファ
（将来は実画面）に表示される。これが DESIGN.md の M1 完了条件。

**Why this priority**: M1 のゴールそのもの。US1・US2 の統合検証でもある。

**Independent Test**: 実機で起動コマンドを実行し、タイトル画面の描画を
スナップショットで目視確認でき、プロセスがタイトル表示状態で生存し
続けることをログで確認できる。

**Acceptance Scenarios**:

1. **Given** US1・US2 が成立したハーネス、**When** PUKEY を `-dx11` で
   起動する、**Then** タイトル画面が描画される
2. **Given** タイトル画面表示中、**When** 一定時間（目安 60 秒）放置する、
   **Then** プロセスがクラッシュせず表示を維持する

---

### Edge Cases

- X サーバーの起動に失敗した場合、後段（Vulkan/ゲーム）を無理に進めず、
  失敗箇所がログから特定できること
- ICD のロードに失敗した場合、Lavapipe への暗黙フォールバックで
  「成功」と誤認しないこと（列挙されたドライバ名を必ずログに残す）
- PUKEY 起動がタイトル前に落ちた場合、落点（エンジン初期化 / DXVK /
  シェーダコンパイル等）を切り分けられるログが残ること
- adb shell の SELinux ドメインでは wineserver のソケット bind が
  成立しない（実測済み）。検証は必ずハーネスアプリ内プロセスで行う

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: ハーネスアプリは、アプリ内プロセスとして X サーバーを
  起動し、Wine プロセスに `DISPLAY` を渡す構成でなければならない
- **FR-002**: X サーバーの描画結果はフレームバッファのスナップショット
  として取得・目視確認できなければならない
- **FR-003**: Vulkan ICD の配線はホスト側ロード方式（AdrenoTools 方式）とし、
  ゲストへは ICD json を `VK_ICD_FILENAMES` / `VK_DRIVER_FILES` で
  明示しなければならない（INSPECTION.md 要件 10・12）
- **FR-004**: 使用する Turnip は COMPONENTS.md のピン（Purple Turnip T-30）
  とし、列挙されたドライバ名・バージョンをログに記録しなければならない
- **FR-005**: Wine 側の x86_64 X ライブラリ（libX11.so.6 / libXext.so.6）は
  rootfs 側に配置するか Box64 wrapped libs で代替するかを決め、rootfs
  ビルドスクリプトに初期値として焼かなければならない（INSPECTION.md
  要件 6・12）
- **FR-006**: PUKEY の起動は `-dx11` を明示し、DXVK 3.2（ピン）経由で
  行わなければならない。D3D12 経路（VKD3D-Proton）は本仕様の主経路に
  含めない
- **FR-007**: ゲームファイル自体はリポジトリにコミットしてはならない
  （constitution 原則 II、.gitignore の games/ 準拠）
- **FR-008**: 各検証は Galaxy S24 実機のハーネスアプリ内で行い、結果
  （成否・ログ・スナップショット）を記録しなければならない
  （constitution 原則 V）

### Key Entities

- **X サーバー（Xvfb）**: rootfs 内 aarch64 X スタック。フレームバッファ
  方式で描画を検証する
- **Purple Turnip ICD**: `vulkan.purple.so`（T-30、Vulkan 1.4.359）。
  ホストアプリ側でロードし、ゲストからは ICD json 経由で到達する
- **PUKEY**: UE5 タイトル（App 4150720、Win64-Shipping exe、IoStore）。
  `-dx11` 起動が検証条件

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 実機フレームバッファのスナップショットで、Wine GUI
  （notepad）ウィンドウの描画が目視確認できる
- **SC-002**: 実機ログで、Turnip ドライバ（26.3.0-T30 系）の Vulkan
  物理デバイス列挙が確認できる
- **SC-003**: 実機で PUKEY のタイトル画面描画がスナップショットで
  目視確認でき、プロセスが 60 秒以上生存する（＝ M1 完了）
- **SC-004**: 上記すべてがソフトウェアレンダリング（llvmpipe/Lavapipe）
  ではなく、X は Xvfb 経路、3D は Turnip 経路であることがログから
  判別できる

## Assumptions

- ランナーは A（xow64 + Box64）を先行経路とする（DESIGN.md の決定）。
  ランナーB（Proton ARM64EC 分離起動）は本仕様の範囲外（M1 後半の別仕様）
- PUKEY のゲームファイルは実機側にのみ配置し、リポジトリには含めない
- 表示先は当面フレームバッファのスナップショットで足りるものとする
  （実画面サーフェスへの表示は M3 ランチャーUI の範囲）
- メモリガバナーの統合は M2 の範囲であり、本仕様では対象外
