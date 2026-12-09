# 自作Windows互換レイヤー 設計書（2026-12-09 起案）

## 目標
- Galaxy S24（Snapdragon 8 Gen 3 / RAM 8GB）で、Steamの3Dインディーゲームが動く
  独自のWindows互換レイヤー＋ランチャーを作る。
- 最初のターゲット:
  - One More Lawn Demo（App 5435400 / 本編 5378110、DX11、最低8GB RAM、
    Protonでの動作実績あり＝Wine系と相性が良い兆候）
  - PUKEY GODDESS SHOT TRICK（App 4150720、2026-12-08発売、
    Steam Deck Verified / SteamOS Compatible、推奨ランタイム proton-stable
    ＝Protonで公式検証済み。軽量な部類）

## 正直な前提（スコープの線引き）
- Wine相当品をゼロから書くのは数十年規模の仕事で、現実の全プロジェクト
  （Proton / Winlator / GameHub / CrossOver）がそうであるように、
  「翻訳・変換のコア部品はOSSを組み立て、自分たちの新規開発は
  コンテナ管理・メモリ統制・ランチャー・Steam統合に集中する」のが唯一現実的な形。
- 流用するOSS部品（全部ライセンス的にクリーンなものだけ）:
  - Wine（Windows API実装）— GameSir等のフォークではなく本家系をピン留め
  - Box64（x86-64→ARM64 命令翻訳）※FEXと性能比較の上で最終決定
  - DXVK（Direct3D 9/10/11 → Vulkan）＋ 必要なら VKD3D-Proton（D3D12）
  - Turnip（Adreno用オープンソースVulkanドライバ、Mesa）
  - glibc系 rootfs（proot/独自コンテナで展開）
- 自分で作る部分（＝このプロジェクトの実体）:
  1. Androidアプリ（ランチャーUI＋コンテナ管理＋プロセス監視）
  2. **メモリガバナー**：MADV_PAGEOUTウォッチドッグ（DroidDeckで実証済みの方式）を
     最初から組み込み。ゲーム毎メモリ予算、空きメモリ連動の先行退避、
     zRAM＋RAM Plus前提の設計。8GB機専用設計が他実装との差別化点。
  3. rootfsビルドパイプライン（部品のバージョン固定・再現可能なビルド、PC側で実行）
  4. Steam統合：実Steamクライアントを「最初から軽量設定」で運用
     （オーバーレイ無効、webhelper削減、メモリガバナー配下に配置）

## アーキテクチャ概要
- アプリ本体プロセス：UI/管理（軽量に保つ）
- ゲームプロセス（:wine相当を自前で定義）：proot相当の分離環境で
  Box64 → Wine → ゲーム。X/Waylandサーフェスは自前実装 or 既存OSSサーバー流用を検討
- メモリガバナー：ホスト側デーモン的に動作し、全ゲストプロセスの
  maps/pagemapを監視して冷えた匿名ページをMADV_PAGEOUTで退避
  （DroidDeck live patch の発展形：発動下限・上限・backoffは8GB機向けに再設計）

## マイルストーン（検証可能な単位）
- M0 設計＋ターゲット分析（本書）— 完了
- M1 最小ハーネス：UI無しの試験アプリで rootfs を展開し、
  Box64+Wine 経由でテスト用exe（→PUKEY）が起動画面まで到達
- M2 メモリガバナー統合＋PUKEYが最後まで遊べる（軽量・Deck Verified が最初の本命）
- M3 ランチャーUI、ゲーム毎プロファイル、Steam統合
- M4 One More Lawn Demo が遊べるフレームレートで動作、メモリ統制の実測検証

## 未確定・要調査
- Box64 vs FEX の最終選択（M1で両方計測できれば理想、無理なら Box64 先行）
- PUKEY = Unreal Engine 5 確定（2026-12-09、PC版ファイルで確認：IoStore .ucas/.utoc、Win64-Shipping exe、1.17GB）。UE5は既定D3D12なので -dx11 起動（DXVK経路）がM1/M2の検証項目
- One More Lawn のエンジン特定（PC Steamには無し。DroidDeck経由で遊んだためファイルはスマホ側）
- 描画サーフェス方式（X11サーバー流用 vs Wayland自前）
- プロジェクト名（仮置き。ユーザーが決める）

## 環境
- ビルド：ユーザーのPC（WSL2/Docker想定）＋このVMのツールチェーン
- 実機検証：Galaxy S24（adb、PC経由）
- 作業場所：~/workspace/winlayer/
