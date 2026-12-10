# WinLayer Constitution

<!--
  本書は DESIGN.md（2026-12-09 起案）および COMPONENTS.md に既に明記されている
  プロジェクト原則を、Spec Kit の constitution 形式へ移植したものである。
  新しい原則は追加していない。原則を変更する場合はまず DESIGN.md を改訂し、
  本書をそれに追随させること。
  Source of truth: DESIGN.md / COMPONENTS.md / INSPECTION.md
-->

## Core Principles

### I. OSS 部品のみ・バージョン固定（Pinned OSS Only）

- 翻訳・変換のコア部品（Wine / Box64 / DXVK / VKD3D-Proton / Mesa Turnip /
  rootfs）は、ライセンス的にクリーンな OSS のみで構成する。バージョンは
  COMPONENTS.md のピニング・マニフェストで固定し、変更時は根拠（一次ソース）
  と一緒に記録する。GameSir 等の出所不明なフォークは使わない（本家系を
  ピン留めする）。

### II. 自作コードは MIT・第三者コードは同梱しない（Own Code MIT, Never Vendored）

- 本プロジェクト自身のコード（ランチャー、コンテナ管理、メモリガバナー、
  rootfs ビルドパイプライン）は MIT ライセンスで公開する。
- 第三者のコード・バイナリはリポジトリに取り込まず（no vendoring）、
  ビルド時にピン留めした入手元から取得する。ゲームファイルと署名鍵は
  いかなる場合もコミットしない。

### III. 8GB 機メモリ規律（8 GB Memory Discipline）

- ターゲットは Galaxy S24（Snapdragon 8 Gen 3 / RAM 8GB）専用設計とする。
- メモリガバナー（MADV_PAGEOUT ウォッチドッグ、ゲーム毎メモリ予算、
  空きメモリ連動の先行退避、zRAM＋RAM Plus 前提）を最初から組み込み、
  すべてのゲストプロセスを統制下に置く。分離起動のランナーであっても
  この規律から外れる構成は採らない。

### IV. 2ランナーアーキテクチャ（Two-Runner Architecture）

- ランナーA: xow64-wine 10.12-staging（x86_64 Wine を Box64 v0.4.4 配下で
  実行、glibc proot rootfs 内）。M1 の先行経路。
- ランナーB: proton-wine 11.0-3 ARM64EC（bionic ビルドのため glibc rootfs
  内では動かさず、ホストアプリ側から Android リンカ経由で分離起動）。
- ゲーム毎にランチャー側でランナーを選択できる構成とし、描画サーフェスと
  Purple Turnip ICD（ホスト側ロード、VK_ICD_FILENAMES で配線）は両ランナー
  共通とする。

### V. マイルストーンゲート＋実機検証（Milestone Gates, On-Device Verification）

- 進捗は検証可能なマイルストーン単位（M0〜M4、DESIGN.md）でのみ数える。
- 「動いた」の判定は Galaxy S24 実機での確認をもって行う。ホスト側
  （adb shell 等）では SELinux 制約で成立しない検証を、成立したものとして
  扱わない。未検証の項目は未検証と明記する（COMPONENTS.md の運用を踏襲）。

## 技術制約（DESIGN.md / COMPONENTS.md より）

- rootfs ベース: Ubuntu 24.04 LTS arm64 minbase（glibc 2.39）。
- 主ドライバ: Purple Turnip T-30（.adpkg、ホスト側 AdrenoTools 方式ロード）。
  T24-toasted は比較・フォールバック用。自前 glibc ビルドはフォールバック。
- D3D11 経路は DXVK 3.2 を本線とし、D3D12（VKD3D-Proton 3.2）は保険専用で
  主経路に混ぜない。
- 最初のターゲット: PUKEY GODDESS SHOT TRICK（UE5、-dx11 起動で検証）、
  次いで One More Lawn Demo（DX11）。

## 開発ワークフロー

- 仕様駆動: 機能は specs/ 配下の spec → plan → tasks の順で進める。
- 実測で前提が覆ったら、推測で進めず INSPECTION.md に実測結果を残してから
  設計（DESIGN.md）に反映する（これまでの運用通り）。
- コミットはマイルストーンや検証結果など、意味のある単位で区切る。

## Governance

- 本 constitution と DESIGN.md が衝突した場合は DESIGN.md を正とし、
  本書を追随改訂する。
- 原則の追加・変更はユーザーの明示的な決定を要する。

**Version**: 1.0.0 | **Ratified**: 2026-12-10 | **Source**: DESIGN.md（2026-12-09）
