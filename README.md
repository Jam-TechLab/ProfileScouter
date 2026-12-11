# Profile Scouter

顔を認識して、その人の横へプロフィールを表示するAndroidアプリ。
Kotlin / Jetpack Compose / Material 3 / ARCore / ML Kitを使用。

## 構成

小規模なMVVMを基本に、UIは機能ごと、通信・保存と共通モデルは役割ごとに配置する。

```text
com.example.profilescouter/
├── MainActivity.kt           起動・画面切り替え
├── ui/
│   ├── scouter/             AR画面・ScouterState・カード・追跡と座標変換
│   ├── conversation/        会話履歴画面・ConversationViewModel
│   ├── registration/        自分のプロフィール・登録と編集・X連携の入口
│   ├── settings/            接続・録音時間・カメラ表示の設定
│   ├── connection/          接続設定画面
│   ├── designsystem/        共通UI部品
│   └── theme/               色・書体
├── data/
│   ├── conversation/        会話Repository・HTTPクライアント・応答解析
│   ├── recognition/         顔認識Repository・認識応答の検証
│   └── registration/        登録Repository
├── model/                   人物・顔・会話・登録のデータと判定規則
└── core/
    ├── camera/              画像取得・変換・JPEG化
    └── network/             接続先URL・APIパスの共通検証
```

画面の操作をViewModelへ渡し、ViewModelがRepositoryを呼んで表示状態を更新する。
登録と会話のように画面回転・切り替えをまたいで保持する状態はViewModelが担当する。
ARの認識状態はカメラ画面と一緒に終了するため、`ui/scouter/ScouterState.kt` という画面専用の状態ホルダーを使う。
カメラ・アンカー・描画はAR画面の寿命に合わせて管理する。

`ConversationRepository` は通信と端末保存の窓口。送信後の最新会話取得もここで行い、ViewModelはHTTPクライアントを直接生成しない。
認識JSONの解析は `data/recognition/FaceResponse.kt`、データ型は `model/FaceRecognition.kt` に分ける。
テストのパッケージも対象コードと同じ配置にする。

この規模では空のRepositoryインターフェース・UseCase層・DIライブラリを追加しない。
既存クラスに役割を持たせ、未使用の旧実装は残さない。履歴はGitを参照する。

## 開発・連携

- 通信仕様：`API_CONTRACT.md`
- UIの共通ルール：`DESIGN_SYSTEM.md`
- ビルド：`gradlew.bat :app:assembleDebug`
- 単体テスト：`gradlew.bat :app:testDebugUnitTest`
- スマホとPCを同じWi-Fiへ接続し、アプリにPCのLAN内IPを設定する。
- 起動時からPC認識を有効にする。接続先が未設定の場合は設定へ案内する。AR画面で認識を停止・再開できる。
- 顔認識・プロフィール登録と更新・会話履歴は「設定 → PCに接続」の同じ接続先を使う。登録画面に接続設定を置かない。
- Depthは使用せず、顔幅から距離を概算する。
- 下部の「カメラ／会った人／設定」で切り替える。カメラを離れるとカメラと録音は終了し、音声の送信・応答待ちは続ける。
- 「会った人」は自分と認識した相手の顔写真を並べる。相手の詳細では認識時に保存した所属・プロフィールと会話履歴を表示する。以前のデータは次回の認識でプロフィールを補う。
- 自分を開くとプロフィールを閲覧・編集できる。既存の登録を使う場合は人物詳細の「自分のプロフィールとして使う」で端末内の人物IDを紐付ける。これは本人認証ではない。
- 更新は新規登録へフォールバックせず、同じ人物IDへのPUTを送る。PC側は未実装であり、仕様はAPI_CONTRACT.mdを参照。未対応の場合はエラーを表示し、端末情報も保存成功扱いにしない。
- 登録写真はアプリ内のCameraXで撮影し、毎回インカメラから開始する。必要なら背面へ切り替え可能。撮影中も正面・左右の向きの案内を表示する。インカメラのプレビューは鏡像、保存JPEGは左右反転なしとし、既存のEXIF補正・顔検証・JPEG化を通す。AR画面の背面カメラには影響しない。
- 顔枠・追跡ID・距離・認識の詳細は、設定の「カメラ表示・動作確認」で切り替える。通常は名前・所属・要約を中心に表示する。

実機のカメラ・AR・PCとの結合は、ビルドや単体テストとは別に確認する。

## X連携を含む新規登録

「会った人 → 自分」からX認証を始め、アプリへ戻った後にPCへ認証状態を照会する。
新規登録にはX認証が必要。同じ「PCに接続」のアドレスを使い、別のX開始URLは設定しない。
自己紹介と直近20件までの本人の投稿（返信・リポスト除外）からプロフィール案を作る。
案とXの自己紹介は、ボタンで明示的に入力欄へ反映し、編集・確認してから3方向の写真と登録する。
要約中も入力・撮影を進められる。投稿なし・取得失敗・要約失敗は理由を表示し、手入力と再試行を選べる。

PC側には元zipに加え、自動復帰と要約APIが必要。契約は [API_CONTRACT.md](API_CONTRACT.md) を参照。
PCでstate・PKCEを検証し、OAuthトークンやClient SecretをAndroidや復帰URLへ渡さない。
アプリは自分で開始した登録IDを照合し、ディープリンクだけでは認証成功にしない。
自動復帰に失敗して手動で戻った場合も認証状態を確認できる。
登録セッションを失うプロセス終了時はX連携からやり直す。既存人物へのX追加やプロフィール更新APIは別途対応が必要。

## 会話録音・共有履歴

人物認識をきっかけに録音し、相手の会話履歴をPCへ追加する。録音者の本人識別は不要。
設定・操作・実装の入口・実機確認の範囲は [CONVERSATIONS.md](CONVERSATIONS.md) を参照。
