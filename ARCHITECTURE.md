# アーキテクチャ

| 責務 | 実装 |
| --- | --- |
| ホームと起動 | `HomeActivity` が LauncherApps から各プロファイルのアプリを取得し、起動とアプリ情報を処理。 `AppSearch` が表示名と端末内辞書から検索キーを作成 |
| 試験画面 | `GlassLabActivity`。比較、パラメーター選択、SAF JSON、Photo Picker、フレーム診断 |
| 設定 | `GlassConfig`／`Parameter`／`GlassPreset`。範囲と初期値の単一の定義。JSON は `ConfigJson` で検証し、`LabSettingsStore` で保存 |
| 形状・入力 | `GlassShape`／`GlassScene`。レンズと隣接形状、描画座標、光源。 `GlassPlaygroundView` がジェスチャーを画面座標の状態へ変換 |
| 背景 | `BackdropSource` が BitmapShader と center-crop／パン行列を共有。Lab の Bitmap は写真選択または組込みパターンから取得 |
| ホームの壁紙 | `WallpaperRepository` が Photo Picker の画像を長辺 2,400 px 以下に縮小し、アプリ専用領域へ原子的に保存。表示モードと切り抜き位置は別の設定に保持 |
| ホームの入力と合成 | `HomeGesture` と `GestureModel` が画面のスワイプを検索・索引・アプリ選択へ移す。開始点と方向で、Android のナビゲーション、一覧のスクロール、アプリ行のタップを判別する。 `OpticalField` は同じ写真と切り抜き行列を壁紙とレンズで共有 |
| 描画 | `GlassRenderer` が API・ハードウェア Canvas・品質設定を評価。内部の `AgslRenderer` が AGSL を設定し、`BackdropBlur` が対応端末の RenderEffect を担当 |
| 品質計測 | `EffectQuality`／`SamplingQuality` と `LabFrameMonitor`。UI で品質を選択し、計測は診断をオンにしたときに開始 |

Lab は `GlassRenderer.draw` で背景とガラスを描画します。ホームは背景を一度描いてから `GlassRenderer.drawSurface` を呼びます。写真は端末内で読み込みます。お気に入りはユーザーシリアルとコンポーネントをキーに保存します。

横ドラッグが認識されると、全アプリ一覧と進行方向の Liquid Glass 索引を表示します。文字が変わる境界で LazyColumn を対応グループへ移し、選択中の文字を索引の反対側の固定見出しへ渡します。索引のレンズは文字の下に描画し、背景と同じ壁紙をサンプリングします。指を離しても一覧が開いたままになり、行のタップでアプリを起動します。パッケージの変更や複数指によって進行中の選択を取り消します。アプリ ID とお気に入り・Lab プリセットの保存キーは従来と共通です。



## 0.4.0の入力・描画

`HomeGesture`は指を置いたときのアプリ行と索引レールの位置を取得する。移動がタッチスロップを越えた時点で方向を確定し、横入力はアプリ行で個別アクション、空白で索引へ送る。索引レールでは上下に文字を選ぶ。行の縦操作は一覧に引き渡す。Androidのシステムジェスチャー領域と表示カットアウトは入力判定から外す。

`HomeAppearance`の設定と端末の文字設定からホーム行の高さを測り、一覧の表示領域を行高の整数倍にする。既存の登録IDから順序リストを移行できる。非表示は別のID集合に保存する。

`OpticalField`は壁紙表示と検索、索引、アクションに共通のBackdropSourceを渡す。アクションは指の進捗で一つのSDFの境界を更新し、Dynamicでは補助形状を融合する。OriginalではGlassRendererの生成も省く。旧版のガラス設定はCustomに引き継ぐ。Customの個別質感は既存のLab JSON v1を利用する。

`AppCommand`は行に追加する操作の入口。Androidが公開するショートカットの列挙・起動はHomeActivityが担当する。利用できるショートカットは所属プロファイルと既定のホームに設定されているかどうかに依存する。


## 0.4.1の通知プレビュー

AndroidのNotificationListenerServiceを使う。サービスは接続と通知の変更を通知し、本文の取得は表示中のアプリパネルから行う。パッケージ名とユーザープロファイルで絞り込み、有効な通知を新しい順に最大8件表示する。ロック中は取得を止め、ウィンドウが離れるとパネルから本文を外す。通知の内容は保持用のデータベースや設定に書き込まない。通知に公開されたPendingIntentを使い、遷移先がない場合は元のアプリを起動する。

[Androidの通知リスナー](https://developer.android.com/reference/android/service/notification/NotificationListenerService)


## 0.4.2の設定面と長押し

ホーム・索引・検索の長押しはHomeGestureのアクション遷移を使う。行の位置と既存のSDFを使い、スワイプと同じActionSurfaceを表示する。設定のパネルは同じOpticalField、BackdropSource、アクション用の質感を利用する。設定ページ間は専用の画面状態で遷移し、スクロール位置を保持する。アプリ情報と通知アクセスはAndroidが管理する画面に遷移する。
