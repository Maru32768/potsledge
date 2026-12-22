# AGENTS.md

Minecraft 1.21.1の地形を大壺とハンマーで登るFabric Mod｢Pot & Sledge｣。マッピングは公式のMojangマッピングなので、クラス名はFabricの資料に多いYarnの名前(`Identifier`、`World`)ではなく`ResourceLocation`、`Level`になる。

README、`docs/`は日本語で書く。ゲーム内の文言はJavaに書かず、`ja_jp.json`と`en_us.json`の両方に入れる(`LangTest`がキーの漏れを調べる)。コードのコメントとコミットメッセージは英語で書き、コミットは`feat:`･`fix:`･`docs:`などで始める。

## コマンド

Gradleの起動にJDK 25、コンパイル･テスト･ゲームにJDK 21を使う。PowerShellでは`./gradlew`を`.\gradlew.bat`と書く。

```sh
./gradlew check                                # 静的解析･書式検査･すべてのテスト
./gradlew spotlessApply                        # Javaを整形
./gradlew spotlessCheck                        # Javaの書式だけ検査
./gradlew :buildSrc:test                       # 波括弧を補う整形処理のテスト
./gradlew :test --tests "*AcceptanceTest"      # 1クラス
./gradlew :test --tests "*AcceptanceTest.quickDownwardPushLaunchesHigh"  # 1メソッド(jqwikの@Propertyも同じ)
./gradlew build --no-daemon                    # jigu gateが走らせるもの。JARはbuild/libs/
./gradlew runClient                            # 開発用のクライアント(run/)
./gradlew buildStage                           # デモコースのデータパックをbuild/stageに書く
./gradlew climbStage                           # デモコースを登る入力を探す(最長900秒、checkには入らない)
```

MODのコンパイル時にError Proneの警告もエラーにする。NullAwayは`main`と`client`を検査する。nullを許す値は`org.jetbrains.annotations.Nullable`で示す。enumのswitchは`errorprone-checks`の独自ルールに従い、`default`を使わず全定数を列挙する。

## 構成

### ソースセット

- `src/main`はクライアントとサーバーの両方、`src/client`はクライアントだけで動く。`main`から`client`のクラスは参照できないので、`main`が`client`を呼ぶところは`PotEntity`のstaticなフック(`clientDriverTick`、`driverSound`)にして、`ClientPotController`が初期化のときに中身を入れる。
- `src/test`には、テストのほかにデモコースのツール(`stage`パッケージ)がある。ツールはJARに入らず、`buildStage`と`climbStage`がテストのクラスパスで動かす。

### 物理は進行平面の2次元

- `physics`パッケージはMinecraftのクラスを使わない。そのためテストはゲームなしで動く。この境界を保つ。
- 入口は`HammerPhysics.substep`で、1/320秒だけ`PotPhysicsState`を進め、接触の強さ(`Impact`)を返す。体とヘッドの2つの質点、モーター、地形との接触は`Solver`がまとめて解く。
- 座標は平面の横がu、縦がvで、`PlaneBasis`と`PotPhysicsState`の原点(`originX`、`originZ`)がワールドのx･zへ戻す。平面を回すと、原点が今の位置へ移ってuは0になる。
- 地形は`CollisionWorld.slice`が返す、平面で切った箱の一覧。実装は2つある。`LevelCollisionAdapter`はワールドのブロックを切り、摩擦を`Surface`の表から、表に無ければ`BlockMaterials`の材質ごとの既定値から決める。テスト側の`StageTerrain`はデモコースを切る(ゲームのレジストリだけを立ち上げる)。

### クライアントが物理を進め、サーバーは検査する

- `ClientPotController.onRenderFrame`(`RenderMixin`が呼ぶ)が、描画フレームごとに経過時間ぶんのサブステップを進める。マウスの生のカウントは`MouseMixin`が渡す。16サブステップ(1tick)ごとに`PotStateSyncC2SPayload`を送る。
- サーバーの`PotEntity`は物理を走らせない。届いた状態を`PotSyncQueue`に貯め、tickごとに`PacketValidation.valid`と`clearPath`で検査して、通ったものをエンティティの位置と同期データに入れる。通らなければ世代(`generation`)を進めて`PotCorrection`を返し、クライアントはその姿勢からやり直す。古い世代のパケットは捨てる。
- ほかのクライアントは同期データを読み、補間して描く。傾きはエンティティのピッチに載せて運ぶ。
- 版の違うMOD同士がつながり続けるように、同期の項目は`PotStateSyncC2SPayload.Layout`に新しいレイアウトを足して増やす。すでにあるレイアウトとエンティティの同期データは、そのままにする。
- 搭乗中にバニラの入力･カメラ･描画を差し替えるMixinは`src/client/.../mixin`にあり、`ClientPotController.mounted()`か`active()`を見て搭乗中だけ働く。Mixinを足したら`potsledge.mixins.json`に書く。`defaultRequire`が1なので、注入先が見つからないと起動で落ちる。

### 設定はサーバーが持つ

- 設定は`PhysicsRules`(各プレイヤーが持つ`PhysicsRules.OWN`を除く`PhysicsParams`と、ブロックごとの`Surface`)で、ワールドのファイル、`config/`のファイル、パケットが同じJSONを使う。`WorldRules`がワールドのフォルダに保存し、参加時と変更時に全員へ配る。クライアントの`PhysicsConfigStore`は、届いた設定に自分の`OWN`の値を重ねる。
- 変更は、変える項目だけのJSON(`PhysicsRules.patched`、`null`で既定値に戻す)でサーバーに送る。権限はサーバーが確かめ、断ったときも今の設定を返すので、クライアントの表示は元に戻る。クライアントは、送った変更をその返事が届くまで表示に重ねておく(先に出た設定が後から届いても、変更が巻き戻らない)。画面を開いたときに空のパッチを送るのは、今の権限を聞くため。
- FabricでないサーバーソフトからもFabricのクライアントに設定を配れるように、`PhysicsRules`はMinecraftとFabricのクラスを使わず、パケットはプラグインメッセージで送れる形にしてある。`rules_patch`(クライアント→サーバー)は番号(VarInt)と文字列(JSON)、`rules`(サーバー→クライアント)は返事をする変更の番号(VarInt、返事でなければ0)、真偽値(変更できるか)、文字列(JSON)。文字列はVarIntのバイト数に続くUTF-8。

### 物理を変えるとき

- 先に`docs/physics-spec.md`を読む。挙動の仕様と目標値(元にしたゲームを計測した値)、いっしょに直す場所(`PhysicsParams`の部品を足すときの`RANGES`･`SPECS`･langファイル･`SCHEMA_VERSION`など)が書いてある。受け入れの基準は`AcceptanceTest`で、仕様書と食い違うときはテストに従う。
- 仕様書は受け入れテストのメソッド名と既定値を、READMEは既定値を引用している。どちらかを変えたら、同じ変更で文書も直す。
- `PotPhysicsState`にプリミティブでないフィールドを足すと、`StageClimber.copy`が例外を投げる。そこにコピーの方法を足す。

### デモコース

- 元は`demo/stage.txt`の断面図で、書式はファイルの先頭にある。`Stage`がこれをデータパック(`stage:build`、`stage:check`)にし、`StageClimber`がゲームと同じ`HammerPhysics`で登れる入力を探して`build/climb.txt`に書く。引数と遊び方はREADMEの｢デモコース｣にある。
- `climbStage`の失敗は、探索が届かなかっただけのこともある。
- コースはゲームの中で手で直されることがある。`stage:build`はコースの範囲に手で置いたブロックを消すので、建て直す前に、ワールドとの違い(`/function stage:check`が出す)を`demo/stage.txt`へ取り込む。
