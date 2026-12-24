# Glass Lab のパラメーター

範囲と初期値は `GlassConfig.kt` の `Parameter` に定義しています。初期設定は Regular Glass です。dp 値は描画時に端末の密度でピクセルへ換算します。

## 光学

| 調整項目 | 単位 | 有効範囲 | 初期値 |
| --- | --- | --- | --- |
| Refraction Strength | 無次元 | 0–2 | 0.9 |
| Refraction Displacement | dp | 0–72 | 32 |
| Refractive Index | 無次元 | 1–2.2 | 1.48 |
| Glass Thickness | dp | 0–48 | 22 |
| Surface Curvature | 無次元 | 0.25–2.5 | 1.05 |
| Bezel Width | dp | 1–42 | 17 |
| Chromatic Aberration | 無次元 | 0–1 | 0.24 |
| Blur Radius | dp | 0–28 | 3 |
| Edge Softness | dp | 0.35–4 | 0.75 |

## 光沢・反射

| 調整項目 | 単位 | 有効範囲 | 初期値 |
| --- | --- | --- | --- |
| Fresnel Intensity | 無次元 | 0–1.5 | 0.55 |
| Specular Intensity | 無次元 | 0–1.8 | 0.78 |
| Specular Width | 無次元 | 0.05–1 | 0.4 |
| Light Direction | ° | -180–180 | -112 |
| Ambient Response | 無次元 | 0–1 | 0.26 |
| Rim Highlight | 無次元 | 0–1 | 0.35 |
| Inner Reflection | 無次元 | 0–1 | 0.34 |

## 色・影

| 調整項目 | 単位 | 有効範囲 | 初期値 |
| --- | --- | --- | --- |
| Tint Alpha | 無次元 | 0–0.9 | 0.105 |
| Saturation | × | 0–2 | 1.12 |
| Brightness | 無次元 | -0.45–0.45 | 0.025 |
| Contrast | × | 0.4–1.8 | 1.04 |
| Shadow Radius | dp | 0–24 | 12 |
| Shadow Opacity | 無次元 | 0–0.85 | 0.34 |
| Tint Color | sRGB 16進 RGB | #000000–#FFFFFF | #BFDFFE |

## 形状・動き

| 調整項目 | 単位 | 有効範囲 | 初期値 |
| --- | --- | --- | --- |
| Corner Radius | dp | 1–60 | 24 |
| Corner Smoothing | 無次元 | 0–1 | 0.3 |
| Press Scale | × | 1–1.25 | 1.065 |
| Spring Stiffness | s⁻² | 50–650 | 310 |
| Spring Damping | 無次元 | 0.22–1 | 0.58 |
| Drag Stretch | 無次元 | 0–1 | 0.45 |
| Merge Strength | dp | 0–46 | 26 |

## 描画品質

| 項目 | 有効範囲 | 初期値 |
| --- | --- | --- |
| Effect Quality | Ultra、High、Balanced、Performance、Compatibility | Balanced |
| Sampling Quality | 3、5、9 タップ。品質設定の上限が優先 | 9 |
| Render Scale | 未対応。最終合成は画面解像度 | — |

Ultra は最大 9 タップ。High は単体で 9、融合時は 5。Balanced は最大 5。Performance は最大 3 で色収差・内側反射を省略します。Compatibility は半透明と輪郭の簡易描画です。Android 12/12L の RenderEffect 経路は Sampling Quality に依存しません。ベベルと角半径は短辺に合わせて上限を下げます。回転・ズームと A–Z はシーン操作で、素材設定とは独立しています。

## 保存形式

JSON の v1 は `version`、`preset`、`reducedMotion`、`tint`、`quality`、`sampling`、`values` を持ちます。色は先頭に # を付けない 6 桁、数値のキーは `Parameter` の列挙名です。未記載の既知パラメーターには初期値を使います。入力は最大 32 KiB です。範囲外の数値、未知のバージョン、壊れた JSON は現在設定を保持したまま拒否します。

シーン選択では Clear Glass、Regular Glass、Thin Glass、Thick Glass、Frosted Glass、Dark Glass、High Refraction、Performance、Custom を利用できます。パラメーター編集は Custom として扱われ、「操作」の保存で再利用できます。書き出しは現在の値を保存します。写真、位置、比較、ジェスチャーの選択は素材 JSON に含めません。

「操作 → ホームのガラスに適用」は現在の素材設定をホーム用に保存します。ホームの検索と A–Z 索引はその素材を使用し、バー幅に合わせて屈折の強さや影を調整します。「壁紙とガラス」では検索・索引の表示をそれぞれ切り替え、ホームの標準質感を復元できます。
