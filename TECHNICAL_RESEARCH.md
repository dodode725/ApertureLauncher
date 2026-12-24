# Phase 0 技術調査

## 調査対象

元の添付は指示書です。作業フォルダを調べ、先行試作の Ukarantya Launcher Stage 12 ソース（既存成果物のスナップショット）を確認しました。方針変更後は独立パッケージの新規実装が対象です。

| 項目 | Stage 12 で確認したこと | 新規ランチャーでの採用 |
| --- | --- | --- |
| UI／ツールチェーン | Compose、Kotlin 1.9.25、Compose compiler 1.5.15、BOM 2024.12.01、AGP 8.7.3、Gradle 8.9、SDK 35、minSdk 26 | 検証済みツールチェーンを使用。独立した Compose Activity と Canvas 描画ビュー |
| 画面／レイヤー | 単一 Activity。壁紙と暗幕の上に五つの Compose Pager ページ | 一画面でお気に入りと全アプリ一覧を切替。壁紙はシステムに描画を委ねる |
| 一覧／索引 | PackageManager、一覧の LazyColumn、右端 Canvas インデックス、文字別のスクロール | LauncherApps、プロファイルとコンポーネント単位の一覧、LazyColumn、押下・ドラッグで索引移動 |
| 入力 | 横ページ、JOG、A–Z、D-pad、長押し操作 | タップ、長押し、索引ドラッグ、検索。Lab で形状と入力を検証 |
| 壁紙 | WallpaperManager.drawable を例外捕捉して画像化 | システム壁紙の表示モードと、Photo Picker で選んだ画像をホームと屈折に使うモード |
| 設定・保存 | 設定、アプリ、ウィジェットを SharedPreferences に分割 | お気に入りと Lab プリセットを別ファイルへ保存 |
| ウィジェット | AppWidgetHost、AppWidget ID を HOME と専用ページに保存 | 標準ホストを後続フェーズの候補に残す |
| 緩和策 | アプリ探索は IO、リストは遅延描画、Flow で操作配送 | IO のアプリ探索とアイコン読込、小領域のガラス描画と後述の共有入力 |

## 実装候補

| 候補 | 確認事項 | 互換性・制約 |
| --- | --- | --- |
| Backdrop 2.0.2 | Layer/Canvas/Combined ソース。色補正、ぼかし、角に沿う lens、色収差、ハイライト。押下時の座標補償、シートでの明示的なソース受け渡し、スライダーでの合成 | Android 12+ の RenderEffect と 13+ の RuntimeShader。公開 Android POM は Kotlin 2.4.21／Compose Multiplatform 1.13.0 系。lens の形状指定に制約。Apache-2.0 |
| Haze 2.2.0 | GlassStyle、GlassOptics、Clear/Regular、Surface/Edge 屈折、コンテナ融合、操作入力、ソースの保持、品質設定とフォールバック | 2026-12-02 のタグ・変更履歴・Maven AAR POM を確認。公開 Android POM は Kotlin 2.4.21／Compose Multiplatform 1.12.2 系。Android 12/12L でぼかし、他のフォールバックはスクリーン色。Apache-2.0 |
| Android Canvas と独自 AGSL | 同じ背景 Shader の共有、座標・法線・断面の可視化、輪郭を共有した融合、描画領域の制御 | 検証用ツールチェーンでガラス用依存関係なし。AGSL は API 33+ のハードウェア Canvas。API 31/32 では RenderEffect で近似、API 26–30 は半透明と光沢 |

Phase 1 では断面・法線・サンプリング座標を個別に観察できることと、Android 専用の小さい描画境界を優先し、独自 AGSL を選定しました。今後は Compose／Kotlin の更新と併せて、Haze のキャプチャ・保持・融合を実機で比較できます。

- AndroidLiquidGlass の [リポジトリ](https://github.com/Kyant0/AndroidLiquidGlass)、[ドキュメント](https://kyant.gitbook.io/backdrop)、[索引](https://kyant.gitbook.io/backdrop/llms.txt)、[Backdrops](https://kyant.gitbook.io/backdrop/api/backdrops.md)、[Effects](https://kyant.gitbook.io/backdrop/api/backdrop-effects.md)、[Interactive Bottom Bar](https://kyant.gitbook.io/backdrop/tutorials/interactive-glass-bottom-bar.md)、[Bottom Sheet](https://kyant.gitbook.io/backdrop/tutorials/glass-bottom-sheet.md)、[Slider](https://kyant.gitbook.io/backdrop/tutorials/glass-slider.md)、[Android POM](https://repo.maven.apache.org/maven2/io/github/kyant0/backdrop-android/2.0.2/backdrop-android-2.0.2.pom)。
- Haze の [リポジトリ](https://github.com/chrisbanes/haze)、[2.2.0 Glass](https://chrisbanes.github.io/haze/2.2.0/effects/glass/)、[変更履歴](https://github.com/chrisbanes/haze/blob/main/CHANGELOG.md)、[2.2.0 リリース](https://github.com/chrisbanes/haze/releases/tag/2.2.0)、[2.0 の設計解説](https://chrisbanes.me/posts/haze-2.0.0/)、[Android POM](https://repo.maven.apache.org/maven2/dev/chrisbanes/haze/haze-glass-android/2.2.0/haze-glass-android-2.2.0.pom)。

## 光学・視認性・壁紙

スネルの法則から屈折角を求め、ベベルの断面勾配に沿って背景座標をずらす考え方を参照しました。Apple の Dynamics／Adaptivity／Principles と HIG の Regular・Clear を確認し、光沢と輪郭が入力について動くこと、文字背景に視認性が必要なことを Lab 設計へ反映しました。 [Liquid Glass in the Browser](https://kube.io/blog/liquid-glass-css-svg/) · [WWDC25](https://developer.apple.com/videos/play/wwdc2025/219/) · [Apple Materials](https://developer.apple.com/design/human-interface-guidelines/materials)

公式資料では Android 13 以降の通常アプリによるシステム壁紙の実ピクセル取得に制約があります。Phase 2 は Photo Picker で選んだ画像・変換をホームの背景と屈折で共有し、システム壁紙モードでは OS の描画と簡易ガラスを利用します。Window Blur はウィンドウをまたぐぼかしで、端末や実行時条件によって有効性が変化します。 [WallpaperManager](https://developer.android.com/reference/android/app/WallpaperManager) · [Photo Picker](https://developer.android.com/training/data-storage/shared/photopicker) · [Window Blurs](https://source.android.com/docs/core/display/window-blurs)

- 描画実装で参照した API。 [AGSL](https://developer.android.com/develop/ui/views/graphics/agsl) · [RuntimeShader](https://developer.android.com/reference/android/graphics/RuntimeShader) · [BitmapShader](https://developer.android.com/reference/android/graphics/BitmapShader) · [RenderEffect](https://developer.android.com/reference/android/graphics/RenderEffect)
- ランチャー、ウィジェット、実機測定の仕様。 [LauncherApps](https://developer.android.com/reference/android/content/pm/LauncherApps) · [AppWidgetHost](https://developer.android.com/reference/android/appwidget/AppWidgetHost) · [Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview)

