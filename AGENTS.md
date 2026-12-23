# AGENTS.md

Pot & SledgeはMinecraft 1.21.1用のFabric Mod。公式Mojangマッピング(`ResourceLocation`･`Level`)を使う。

- `README.md`と`docs/`は日本語、コードのコメントとコミットメッセージは英語で書く。コミットは`feat:`･`fix:`･`docs:`などで始める。
- ゲーム内の文言はJavaに直書きせず、`ja_jp.json`と`en_us.json`の両方に入れる。

## コマンド

Gradleの起動はJDK 25、コンパイル･テスト･ゲームはJDK 21。PowerShellでは`./gradlew`を`.\gradlew.bat`に置き換える。

```sh
./gradlew check                   # 静的解析･書式検査･単体テスト･knotTest･runGameTest
./gradlew spotlessApply           # Javaを整形
./gradlew :buildSrc:test          # JavaBracesのテスト(jar作成時にも自動実行)
./gradlew :errorprone-checks:test # 独自のError Proneルールのテスト
./gradlew knotTest                # Fabric Loader Knot下で全14Mixinの適用監査
./gradlew runGameTest             # サーバー側GameTest(実ワールド･結合･互換)
./gradlew verifyProductionServer  # remap済み配布JARで本番ランチャーのGameTestを実行
./gradlew runClientSmoke          # クライアント自動スモークテスト(UI･描画･統合サーバー)
./gradlew physicsMetrics          # physics-spec.md計測表と処理時間(p50/p95/p99)をbuild/metrics.txtへ出力
./gradlew pitestPhysics           # physicsパッケージの変異テスト(build/reports/pitest)
./gradlew jmhPhysics -PjmhQuick=true # 物理･断面生成のJMHベンチマーク
./gradlew build --no-daemon       # jigu gateのビルド
./gradlew runClient               # 開発用クライアントを起動
./gradlew buildStage              # データパックをbuild/stageに出力
./gradlew climbStage              # 登れる入力を探索(最長900秒、checkの対象外)
```

## 変更時の判断

- 物理を変える前に`docs/physics-spec.md`を読む。仕様と`AcceptanceTest`が食い違えばテストを優先する。挙動や既定値を変えたら、同じ変更で仕様書と`README.md`の該当箇所も直す。
- 版の違うMOD同士が接続できるよう、同期項目は`PotStateSyncC2SPayload.Layout`に新しいレイアウトを足して増やす。既存のレイアウトと`PotEntity`の同期データは変えない。
- Fabric以外のサーバーからも設定を配れるよう、`PhysicsRules`のJSONをプラグインメッセージ(`rules_patch`･`rules`)でやり取りできる形を保つ。
- `climbStage`が失敗しても、探索が足りないだけのことがある。
- `/function stage:build`はコース内に手で置いたブロックを消す。建て直す前にワールドでの変更を`demo/stage.txt`に取り込む。`/function stage:check`が調べるのは奥行き3ブロックの各レーンの中央1列だけ。両端と背景の岩は別に確認する。

## ルールと検査の対応表

| ルール | 機械検査 |
|---|---|
| `dev.marulabs.potsledge.physics`はMinecraft･Fabric･Mixin･MOD内の他パッケージに依存しない | Error Proneの`PhysicsBoundary` |
| enumのswitchは`default`を使わず全定数を列挙する | Error Proneの`DefaultInEnumSwitch`･`MissingCasesInEnumSwitch`、javac |
| 警告をエラーにし、制御文の波括弧とJavaの書式を統一する | `-Werror`、Error Proneの`MissingBraces`、Spotlessの`JavaBraces`と整形設定 |
| `main`･`client`でnullを許す値には`@Nullable`(`org.jetbrains.annotations`)を付ける | NullAway |
| 既定値と範囲は`PhysicsParams.DEFS`に集約し、各部品に同じ範囲のスライダーを`PhysicsTuningCatalog.SPECS`で1つずつ定義する | `PhysicsParams`の初期化、`PhysicsParamsTest`･`PhysicsTuningCatalogTest` |
| ワールドに保存する部品は`PhysicsRules.OWN`を除く全項目。`MEANING_SINCE`は共有部品と1〜`SCHEMA_VERSION`の版だけを指す | `PhysicsRulesTest` |
| `PotStateSyncC2SPayload`の4形式･`PotCorrection`･`PotDismountC2SPayload`･`PhysicsRulesPatchC2SPayload`･`PhysicsRulesS2CPayload`のIDとバイト列、`PotEntity`の同期フィールド名と型の並びを保つ | `WireCompatibilityTest`(期待するバイト列はコーデックと独立に定義) |
| 各`@Mixin`を`potsledge.mixins.json`の対応する側に過不足なく1回ずつ登録し、設定ファイルを`fabric.mod.json`に1回登録する | `MixinRegistrationTest`、`MixinAuditTest`(`knotTest`:実適用監査) |
| 物理の対称性･タイル分割･順序不変性･平行移動･90度回転･極端パラメータ時の有限性と、`Solver`の反復パス数上限･パーサ/コーデックのFuzz耐性を保つ | `PhysicsMetamorphicTest`･`SolverTest`･`FuzzInvariantsTest`･`AdversarialPhysicsTest`･`RobustnessTest` |
| 同期セッションとキューの安全性(サーバーは古い世代を適用しない･クライアントは逆行世代の訂正を拒否･高RTT時のreject後は重複再送しない･キュー8以下)と活性(有限tickで回復)を保つ | `PacketValidationTest`･`SyncProtocolStateMachineTest` |
| `demo/climb.txt`が`StageClimber`および`PotDrive`+`PacketValidation`経由で山頂に到達する | `StageReplayTest` |
| 実サーバー上でレシピ差し替え･設置/搭乗/破壊/NBT･打撃ギミック･薄壁すり抜け拒否･`PotDrive`結合･旧レイアウト互換が通る | `runGameTest`･`verifyProductionServer` |
| `PotPhysicsState.copy()`は全フィールドを写す。`fitToPlane`でヘッドを移したらハンマーの角速度と伸縮速度を0にし、壺の傾きと傾く速さは保つ | `PotPhysicsStateTest` |
| `en_us.json`と`ja_jp.json`でキーと各訳の`%s`の数が一致し、`main`･`client`の翻訳キーが揃う。`docs/physics-spec.md`が参照する`AcceptanceTest`･`HammerPhysicsTest`のメソッドが存在する | `LangTest` |
| `demo/stage.txt`の開始点･ゴール･方向転換点に障害物がなく、ゴールと方向転換点には足場がある。全断面が`view.y() >= 0`を満たす(地下を復元しない`Stage.functions()`の前提) | `StageTest` |
