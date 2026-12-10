# Tasks: 描画スタック配線と PUKEY タイトル到達（M1 完了）

**Input**: Design documents from `/specs/001-pukey-title-launch/`

**Prerequisites**: plan.md (required), spec.md (required for user stories)

**Tests**: 本プロジェクトの検証は Galaxy S24 実機・ハーネスアプリ内での
確認（スナップショット目視＋ログ）であり、自動テストタスクは置かない
（constitution 原則 V）。

**Organization**: spec.md のユーザーストーリー（US1〜US3、すべて P1）
ごとにグループ化する。各タスクの完了条件は実機で確認可能な形で書く。

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 並行実行可（別ファイル・依存なし）
- **[Story]**: 対応するユーザーストーリー

---

## Phase 1: Setup（現状確認）

**Purpose**: 着手前に「何が既にあり、何が未検証か」を実物で確定させる

- [ ] T001 [P] ハーネス現行コードの確認：`harness/src/dev/winlayer/harness/MainActivity.java` の Xvfb 実証フロー（Xvfb 起動→notepad→フレームバッファ取得）の現状を読み、未実装・未検証の箇所を洗い出す
- [ ] T002 [P] rootfs 側 X スタックの確認：`build/build-rootfs.sh` と `build/fetch-x-arm64.sh` で投入される .deb セット（Xvfb、xserver-common 等）とピンが COMPONENTS.md と一致するか確認する
- [ ] T003 [P] Turnip 資産の確認：`components/turnip/` の T-30 .adpkg の中身（`vulkan.purple.so`、meta.json、driverVersion 26.3.0-T30 系）が INSPECTION.md の記録と一致するか確認する

---

## Phase 2: Foundational（X ライブラリ供給の決定）

**Purpose**: US1・US3 の両方が依存する x86_64 X ライブラリの供給方法を決める

- [ ] T004 winex11.so の NEEDED（libX11.so.6 / libXext.so.6、x86_64）を rootfs に実ライブラリで配置するか Box64 wrapped libs で代替するかを、実機でのロード可否で決める（INSPECTION.md 要件 6）
- [ ] T005 T004 の決定を `build/build-rootfs.sh` に反映し、rootfs を再ビルドして実機へ再展開できる状態にする

**Checkpoint**: rootfs が再現可能にビルドでき、X ライブラリの供給方法が確定している

---

## Phase 3: User Story 1 - X サーバー経由で Wine GUI が描画される (Priority: P1)

**Goal**: Xvfb 上で Wine GUI（notepad）がフレームバッファに描画される

**Independent Test**: 実機で X 実証フローを実行し、フレームバッファの
スナップショットに notepad ウィンドウが描画されていることを目視確認する

- [ ] T006 [US1] `harness/src/dev/winlayer/harness/MainActivity.java` の X 実証フローを実機で実行可能な状態に整える（Xvfb 起動、DISPLAY=:0 の受け渡し、フレームバッファ取得、後始末）
- [ ] T007 [US1] ハーネス APK をビルドして Galaxy S24 にインストールし、X 実証フローを実行する
- [ ] T008 [US1] フレームバッファのスナップショットを取得し、notepad ウィンドウの描画を目視で確認する（SC-001）。結果とスナップショットを記録する
- [ ] T009 [US1] フローを再実行し、残留プロセス等に阻害されず再現することを確認する

**Checkpoint**: US1 成立（SC-001 達成）

---

## Phase 4: User Story 2 - Purple Turnip ICD 経由で Vulkan が GPU に到達する (Priority: P1)

**Goal**: Wine 側 Vulkan が Turnip ICD で Adreno 750 を列挙する

**Independent Test**: 実機ハーネス内から Vulkan デバイス列挙を行い、
Turnip（26.3.0-T30 系）の物理デバイスが返ることをログで確認する

- [ ] T010 [US2] .adpkg を展開し、`vulkan.purple.so` と meta.json をホストアプリ側の配置先（AdrenoTools 方式でロードできる場所）へ置く手順を確立する
- [ ] T011 [US2] ゲスト向け ICD json を作成し、Wine 起動時の環境変数（VK_ICD_FILENAMES / VK_DRIVER_FILES、必要に応じ WINEDLLPATH / LD_LIBRARY_PATH）を `MainActivity.java` の Wine 起動経路に配線する
- [ ] T012 [US2] 実機で Vulkan デバイス列挙を実行し、列挙されたドライバ名・バージョンが Turnip（26.3.0-T30 系）であることをログで確認・記録する（SC-002）。Lavapipe のみ列挙された場合は失敗として落点を記録する
- [ ] T013 [US2] winevulkan 経由のデバイス生成まで進むことを確認する。ICD ロードに失敗する場合は T-30 と T24-toasted の A/B を行い、結果を INSPECTION.md に追記する

**Checkpoint**: US2 成立（SC-002 達成）

---

## Phase 5: User Story 3 - PUKEY が -dx11 でタイトル画面に到達する (Priority: P1)

**Goal**: PUKEY を -dx11 で起動し、タイトル画面到達をもって M1 を完了する

**Independent Test**: 実機で起動し、タイトル画面のスナップショット
目視確認とプロセスの 60 秒生存を確認する

- [ ] T014 [US3] PUKEY のゲームファイルを実機側の所定配置に置く（リポジトリには含めない。FR-007）
- [ ] T015 [US3] DXVK 3.2 の DLL セットをプレフィックスに配置し、`-dx11` 起動コマンドをハーネスから実行できるようにする
- [ ] T016 [US3] 実機で PUKEY を `-dx11` で起動し、タイトル画面のスナップショットを取得して目視確認する（SC-003）
- [ ] T017 [US3] タイトル表示状態でプロセスが 60 秒以上生存することをログで確認する（SC-003）
- [ ] T018 [US3] 描画経路が X=Xvfb、3D=Turnip であることをログから判別できる形で記録する（SC-004）。タイトル前に落ちた場合は落点を切り分けて INSPECTION.md に実測として追記する

**Checkpoint**: US3 成立（SC-003 / SC-004 達成）＝ M1 完了

---

## Phase 6: 仕上げ

- [ ] T019 M1 完了を DESIGN.md のマイルストーンに反映し、検証結果（スナップショット・ログ要約）へのリンクと一緒にコミットする
- [ ] T020 [P] 次仕様（ランナーB 分離起動、または M2 メモリガバナー）の起案メモを specs/ の外（DESIGN.md の未確定事項）へ残す

---

## Dependencies & Execution Order

- Phase 2（X ライブラリ供給）は US1 の前提。US2 は US1 と並行可能だが、
  統合確認は US1 成立後
- US3 は US1・US2 の両方の成立が前提（描画＋GPU 経路の統合検証）
- T013 の A/B 結果次第で T010 の配置手順に戻ることがある

## Notes

- すべての検証はハーネスアプリ内プロセスで行う。adb shell では
  SELinux 制約により wineserver が成立しない（INSPECTION.md 実測）
- 失敗を「成功」と取り違えないため、ドライバ名・バージョンのログ
  記録を各フェーズの完了条件に含めている（FR-004 / SC-004）
