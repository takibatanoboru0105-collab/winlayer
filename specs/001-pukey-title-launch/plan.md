# Implementation Plan: 描画スタック配線と PUKEY タイトル到達（M1 完了）

**Branch**: `001-pukey-title-launch` | **Date**: 2026-12-10 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/001-pukey-title-launch/spec.md`

## Summary

ハーネスアプリ内の Wine スタック（起動実績あり）に描画経路を足す。
(1) rootfs 内 Xvfb をアプリ内プロセスで動かしフレームバッファで描画を
検証する。(2) Purple Turnip T-30 をホスト側でロードし、ICD json を
環境変数でゲストに指すことで Wine/DXVK から Adreno 750 に到達させる。
(3) その統合状態で PUKEY を `-dx11` 起動しタイトル到達をもって M1 完了
とする。すべて Galaxy S24 実機・ハーネスアプリ内プロセスで検証する
（adb shell では SELinux 制約で wineserver が成立しないため）。

## Technical Context

**Language/Version**: Java（Android ハーネスアプリ）、bash（rootfs ビルド）、
proot ゲスト内は x86_64 ELF を Box64 経由で実行

**Primary Dependencies**（すべて COMPONENTS.md のピン）:
xow64-wine 10.12-staging / Box64 v0.4.4（SD8Gen3 プロファイル）/
DXVK 3.2 / Purple Turnip T-30（.adpkg）/ Xvfb（Ubuntu 24.04 の
xorg-server 21.1.12 系、build/fetch-x-arm64.sh のピン）

**Storage**: rootfs はアプリ専用ストレージに展開。ゲームファイルは
実機側のみ（リポジトリ外）

**Testing**: 実機検証（フレームバッファのスナップショット目視＋ログ確認）。
ホスト側自動テストは対象外

**Target Platform**: Galaxy S24（Snapdragon 8 Gen 3 / Adreno 750 /
RAM 8GB / Android、非 root）

**Project Type**: mobile-app（Android ハーネス）＋ build pipeline

**Performance Goals**: 本仕様ではフレームレートは問わない（タイトル
到達が目的）。性能検証は M2/M4 の範囲

**Constraints**: 8GB メモリ規律（constitution III）。検証はアプリ内
プロセスでのみ成立（adb shell の SELinux ドメインでは unix ソケット
bind 不可、INSPECTION.md 実測）。ゲームファイル・署名鍵はコミット禁止

**Scale/Scope**: ハーネスアプリ＋rootfs ビルドスクリプトの改修のみ。
ランチャーUI・メモリガバナーは範囲外

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

- 原則 I（OSS ピン）: 使用部品はすべて COMPONENTS.md のピン済み OSS。
  X スタックは Ubuntu 24.04 のピン済み .deb セット。新規部品の追加なし ✅
- 原則 II（MIT・非同梱）: 変更は自作コード（ハーネス/rootfs スクリプト）と
  仕様文書のみ。Turnip 等のバイナリは従来通りビルド時取得で、リポジトリに
  取り込まない。ゲームファイルはコミットしない ✅
- 原則 III（8GB 規律）: 本仕様は新規の常駐プロセスを増やさない
  （Xvfb は検証対象プロセスと同一ライフサイクル） ✅
- 原則 IV（2ランナー）: 本仕様はランナーA のみ。ICD 配線は両ランナー
  共通の設計（ホスト側ロード）のまま実装し、B を妨げない ✅
- 原則 V（実機検証）: 全タスクの完了条件を実機ハーネス内での確認に
  ひも付ける ✅

## Project Structure

### Documentation (this feature)

```text
specs/001-pukey-title-launch/
├── spec.md              # 仕様（作成済み）
├── plan.md              # 本書
└── tasks.md             # タスクリスト
```

### Source Code (repository root)

```text
harness/
├── src/dev/winlayer/harness/MainActivity.java   # X 実証フロー、環境変数配線
└── build.sh                                     # ハーネス APK ビルド
build/
├── build-rootfs.sh        # X スタック投入、ICD/環境変数の初期値
└── fetch-x-arm64.sh       # X スタック .deb のピン取得（既存）
components/
└── turnip/                # Purple Turnip T-30 .adpkg（取得済み・非コミット対象）
```

## 実装アプローチ

### Phase A: X サーバー描画の実証（US1）

- 既存の Xvfb + notepad 実証フロー（MainActivity）を実機で実行し、
  フレームバッファ（`root/fb/Xvfb_screen0`）のスナップショットを取得する
- winex11.so が必要とする x86_64 版 libX11.so.6 / libXext.so.6 の供給方法
  （rootfs 配置 vs Box64 wrapped libs）を実測で決め、build-rootfs.sh に焼く

### Phase B: Turnip ICD 配線（US2）

- .adpkg を展開し `vulkan.purple.so` と meta.json をホストアプリ側の
  配置先へ置く（AdrenoTools 方式）
- ゲスト向け ICD json を用意し、Wine 起動時の環境変数
  （VK_ICD_FILENAMES / VK_DRIVER_FILES、必要に応じ WINEDLLPATH /
  LD_LIBRARY_PATH）をハーネスから渡す
- Vulkan デバイス列挙を実機ログで確認し、ドライバ名が Turnip
  （26.3.0-T30 系）であることを記録する。Lavapipe 列挙のみの場合は
  失敗として扱う

### Phase C: PUKEY 起動（US3）

- PUKEY を実機側の所定配置に置き（リポジトリ外）、`-dx11` で起動
- タイトル画面のスナップショット取得とプロセス生存（60 秒）を確認
- 失敗時は落点を DXVK ログ（DXVK_LOG_LEVEL / ワインのデバッグ出力）で
  切り分け、INSPECTION.md に実測として追記してから対処する

## リスクと未確定事項

- A750 で T-30 ICD が列挙できるかは実機検証まで未確定
  （meta.json に GPU リストが無く、INSPECTION.md でも未検証扱い）。
  失敗時は T24-toasted との A/B、それでも駄目なら Mesa 自前 glibc
  ビルド（フォールバック）へ切り替える
- UE5 のシェーダコンパイルが 8GB 機のメモリに収まるかは未検証。
  収まらない場合の扱い（M2 のメモリガバナー先行投入など）は落点の
  実測を見て別途判断する
- X の表示先がフレームバッファ止まりのため、実画面表示は本仕様の
  完了条件に含めない（DESIGN.md の未確定事項として継続）
