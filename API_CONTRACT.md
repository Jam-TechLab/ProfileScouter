# ProfileScouter 認識API v1

## 人物登録API（2026-12-11 新DB・X連携に更新）

サイトの入力・3方向撮影をComposeへ移管する。特徴量抽出とDB保存はPCで実行。
登録・認識・履歴・X連携は「設定 → PCに接続」の同じベースURLを使う。
http:// は省略可。登録パスは `/register` 固定。旧Flask版の登録項目名から変更した。

`POST /register`、`Accept: application/json`、`Content-Type: multipart/form-data`。

| 項目 | 内容 |
| --- | --- |
| name | 必須、100文字以内 |
| affiliation | 任意、100文字以内 |
| bio | 任意、1000文字以内 |
| registration_id | X認証済みの登録セッションID、必須 |
| front_image | 正面JPEG |
| left_image | 本人の左側面JPEG |
| right_image | 本人の右側面JPEG |

写真は向きを補正し最大辺1280pxのJPEGにして送る。正面はML Kitで1人の顔を確認。
左右の横顔は端末の顔検出を必須にせず、最終的な顔特徴量抽出の可否はPCが判断する。
フォーム全体15MB以下。接続タイムアウト5秒・読取タイムアウト60秒。
登録写真は切り抜かず、撮影写真全体を送る。認識用face_crop契約とは別。

成功：HTTP 200または201、`Content-Type: application/json`。

```json
{"success":true,"person_id":123}
```

person_idは正の整数。追加のname/attributesは任意で、Androidは必須扱いしない。
入力失敗400・サイズ超過413・内部失敗500：

```json
{"success":false,"message":"登録できない理由"}
```

HTML・不正JSON・不正IDは成功扱いしない。自動リトライやリダイレクトは行わない。
通信断や応答不正では登録済みの可能性があるため、PC側の登録状況を確認するよう表示し、
手動再送にも確認を挟む。アプリは成功応答後に一時写真を削除する。
画面回転中の送信はActivityのViewModelで維持し、同じ登録を自動再送しない。
プロセス再作成で前回の結果を失った場合も未確認として扱う。

既存の端末内仮登録データは自動送信・移行・削除しない。今回の画面は新規登録専用で、
PC側データの編集・削除やフォロー認可は未対応。

### X認証とプロフィール案

1. `POST /registration/start?client=android` → `{"success":true,"registration_id":"..."}` 。登録IDは16〜128字の英数字・ハイフン・アンダースコア。
2. 外部ブラウザで `GET /x/login?registration_id=...` 。PCがOAuth 2.0 PKCE/S256とstateを管理。
3. PCの `/x/callback` で認証後、固定の `profilescouter://x/callback?registration_id=...` へ303で戻す。認証キャンセル・失敗時も、検証済みstateがあれば戻す。任意の復帰URLは受けない。
4. Androidは開始したIDと照合し `GET /registration/{id}/status` を取得。status、x_authenticated、userの3つで確認する。ブラウザからの復帰自体を成功とは扱わない。
5. `POST /registration/{id}/summary` で作成開始、`GET /registration/{id}/summary` で2秒ごとに確認。1リクエストは15秒、待機は最大15分。重複POSTで同じ処理を増やさない。

```json
{"registration_id":"...","status":"x_authenticated","x_authenticated":true,"user":{"id":"42","username":"sample","name":"表示名","description":"自己紹介"}}
```

```json
{"status":"ready","summary":"プロフィール案の本文","post_count":5,"message":""}
```

要約の状態はpending/ready/unavailable/error。pending時はsummary:null。ready以外を案として反映しない。
自己紹介と直近20件までの本人投稿を使い、返信・リポストは除く。100〜200字程度を指示するが、情報が少なければ短くする。
投稿なし・取得失敗・要約失敗は手入力で継続可。X認証の必須条件は維持する。
作成済み案はセッションに保持し、本人が確認して登録するまでDBへ書かない。Xの案と会話要約を混同しない。
PC側の登録セッション30分、OAuth state10分。再起動や複数worker間でセッションは共有されないため、単一workerで実行。
元の新zipに自動復帰・投稿取得・要約APIはないため、PC側拡張の反映が必要。

---

AndroidとPythonの結合はこの仕様を基準にする。2026-10-30にAndroid側で先行定義。Python担当は顔認識方式やDBの内部構造を自由に実装してよい。

## 接続

- 同じWi-Fi内で担当PCのAPIへ接続する。
- ベースURL例：`http://192.168.1.10:8000`。スマホにはPCのIPv4を設定する。
- PCはAPIを`0.0.0.0:8000`で起動する。スマホから`localhost`や`0.0.0.0`へ送信しない。
- 本仕様は開発LAN用。インターネット公開やログイン・閲覧認可はまだ対象外。

## GET /health

パスは設定で変更可能。接続確認GETの初期値は`/health`、画像送信POSTの初期値は`/recognize`。例えば`/hello`と`/image`に変更でき、自動送信も保存された画像送信パスを使用する。以下のデータ形式はパスを変更しても同じ。

HTTP 200、`Content-Type: application/json`。

```json
{"status":"ok","schemaVersion":1}
```

既存の`{"status":"ok"}`も接続確認画面では受信できる。

## POST /recognize

### 簡易応答形式（追加対応）

正式v1形式は維持したまま、次の3値だけの応答も受け取れる。

```json
{"displayName":"山田","affiliation":"軽音サークル","bio":"ギター担当です"}
```

- profileで囲まず、トップレベルに3項目を返す。3つとも文字列とし、所属・一言がなければ空文字を返す。displayNameは空文字不可。
- requestId・trackIdなど正式形式の項目を1つでも含めた場合は正式v1として検証する。不完全な正式形式を簡易形式に読み替えない。
- 簡易形式はHTTPリクエストを送った顔へ反映する。リセット・モード変更・顔の見失いによる古い応答破棄は維持。
- 人物IDや類似度は捏造しない。カードは「PROFILE・受信済み」と表示し、正式形式の「照合一致」と区別する。
- 未登録を明示したい場合は、後述の正式v1不一致形式を返す。

`Content-Type: multipart/form-data`。一度に顔1つ、JPEG1枚を送る。リクエスト全体をapplication/jsonにはしない。

| 項目 | 型 | 内容 |
| --- | --- | --- |
| image | file | image/jpeg。ファイル名capture.jpg |
| schemaVersion | form文字列 | `1` |
| requestId | form文字列 | 送信ごとのUUID。応答へそのまま返す |
| trackId | form文字列 | Androidの一時的な追跡対象UUID。応答へそのまま返す |
| capturedAtMs | form文字列 | フレーム取得付近のUnix時刻（ミリ秒）。順序管理・診断用 |
| imageKind | form文字列 | 通常は`face_crop`。手動の全体画像テストは`full_frame` |

`trackId`は登録者のuserIdでもML Kitの数値IDでもない。人物識別には画像を使い、trackIdの値から誰なのかを決めない。

### JPEGの前処理

- ARCoreから取得した、顔検出と同じフレームを使う。
- 縦横回転を補正した正立画像。鏡像化はしない。
- 顔矩形の左右に各25%の顔幅、上下に各25%の顔高さを追加し、画像境界で切る。
- 最大辺512px、縦横比維持、小さい画像の拡大なし、JPEG品質85。
- 顔の傾き・ランドマーク位置合わせはPython側で行う。Android側では顔を変形しない。
- OpenCVで受信するなら、JPEGのbytesを`numpy.frombuffer`と`cv2.imdecode`などでBGR画像へ復元する。
- 余白内に他の顔が入った場合、切り抜き中央の対象顔を優先する。対象が曖昧なら不一致として返し、隣人を選ばない。
- `full_frame`は既存の手動疎通確認用（最大辺960px）。自動の人物別表示は`face_crop`だけ使用する。

Pythonの受信口例：

```python
@app.post("/recognize")
async def recognize(
    image: UploadFile = File(...),
    schemaVersion: int = Form(...),
    requestId: str = Form(...),
    trackId: str = Form(...),
    capturedAtMs: int = Form(...),
    imageKind: str = Form(...),
):
    # 画像を復元し、登録特徴量と照合する。
    # requestIdとtrackIdは変更せず応答へコピーする。
    ...
```

### 一致した場合

HTTP 200、`Content-Type: application/json`。以下のキーは必須。

```json
{
  "schemaVersion": 1,
  "requestId": "受信したrequestId",
  "trackId": "受信したtrackId",
  "matched": true,
  "userId": "user_001",
  "similarity": 0.82,
  "profile": {
    "displayName": "表示名",
    "affiliation": "所属や担当",
    "bio": "一言プロフィール"
  }
}
```

- displayNameとuserIdは空文字にしない。affiliationとbioは省略可能（推奨は空文字）。
- similarityは0〜1の数値。確率や百分率とは限らない。モデル固有のスコアはPython側で仕様に合わせる。
- 「一致」とみなす閾値はPython側で決め、Androidはmatchedを使う。
- プロフィールはPython側がDB担当の処理を呼び、まとめて返す。AndroidからDBへ直接接続しない。

### 未登録・一致しない場合

```json
{
  "schemaVersion": 1,
  "requestId": "受信したrequestId",
  "trackId": "受信したtrackId",
  "matched": false,
  "userId": null,
  "similarity": 0.25,
  "profile": null
}
```

有効なJPEGでも顔が認識できない場合はこの形式（similarityは0でもよい）。不一致はHTTPエラーにしない。

### エラー

- 400：壊れたJPEGなど処理できない入力。
- 422：必須項目の不足や形式違い。
- 503：モデルやDBが利用できない。
- 本文は例：`{"detail":"model not ready"}`。
- Pythonはエラー時に別人の仮プロフィールや前回の成功結果を返さない。

## Android側の送信管理

- 起動時からPC認識を有効にする。PCの接続先が設定済みの場合に、検出した顔を自動送信する。接続先未設定時は送信せず、設定へ案内する。
- 安定して検出できた顔を対象とし、端末全体で同時1リクエスト、開始間隔は最低1秒。
- 複数顔は未送信・最も長く待っている対象から順に処理。
- 一致済みは10秒、不一致・失敗は3秒を基本の再試行間隔とする。
- 認識の停止・再開、空間リセット、追跡対象の再割り当てで、古い応答を無効化する。
- 「停止」は以降の画像取得・送信を停止し、表示結果をクリアする。すでに送ったリクエストはPCで処理される可能性があるが、応答を表示へ反映しない。
- requestId、trackId、schemaVersionを検証。応答時に対象が1200ms以上見失われている場合は表示へ反映しない。
- 人物IDとの一致を得た送信JPEGを長辺144pxへ縮小し、接続先・人物IDごとにアプリ専用noBackupFilesDirへ保存して人物一覧のアイコンに使う。送信JPEG全体や顔写真をGitには保存しない。

PCが準備できたら「PCに接続」でベースURLを保存・接続確認する。AR画面でPC認識を自動的に行う。停止中の場合は「PC認識を再開」を押す。

## 会話連携の人物IDと音声API（2026-11-20）

簡易認識応答に、DBの実人物IDである任意の正の整数 `person_id` を追加できる。
例：`{"person_id":123,"displayName":"登録した人","affiliation":"所属","bio":"最新会話の要約"}`。
従来の3項目だけでも表示できるが、IDがない場合は録音と遭遇一覧への追加を開始しない。
録音者のIDは送信せず、対象人物IDで会話を紐付ける。

音声は同じベースURLの `POST /conversations`、履歴は `GET /persons/{person_id}/conversations`。
詳細は [CONVERSATIONS.md](CONVERSATIONS.md) とPC担当向けREADMEを参照。

## プロフィール更新API（2026-12-04、PC側は実装待ち）

Androidの「会った人 → 自分 → プロフィールを編集」が使う接続仕様。
顔認識・履歴・新規登録・更新は、「設定 → PCに接続」の同じベースURLを使う。
従来の新規登録 `POST /register` は維持する。編集時はこれを呼ばない。

### リクエスト

`PUT /persons/{person_id}/profile`

`Content-Type: application/json; charset=utf-8`

```json
{
  "name": "表示名",
  "department": "所属",
  "description": "自己紹介"
}
```

- person_idは既存の正の整数。必ずこのIDの行をUPDATEし、人物をINSERTしない。
- nameは前後空白除去後1〜100字。departmentは0〜100字、descriptionは0〜1000字。
- 空文字はその項目を空にする指定。同じ内容の再送は同じ状態になる。
- 画像・特徴量・人物ID・会話履歴は変更しない。自己紹介を会話要約の履歴へ追加しない。
- DBのdepartment/descriptionと、認識応答のaffiliation/bioの対応に注意する。
  bioへ最新会話要約を返す既存処理がある場合、そのルールと過去の会話を保持する。

### 成功応答

保存を確定してからHTTP 200、application/jsonで返す。

```json
{"updated": true, "person_id": 123}
```

person_idはリクエストのIDと一致させる。HTMLページやリダイレクトは成功応答としない。
Androidは成功確認後にだけ、端末内の自分のプロフィールを更新する。

### 失敗

- 400または422：入力不正。
- 404：対象人物が存在しない。新しい人物を作る処理に切り替えない。
- 500/503：DB等の処理失敗。
- 例：`{"detail":"Registered person not found"}`。

本人確認・更新権限はPC側のアカウント連携仕様と合わせる。
Androidの「自分のプロフィールとして使う」は端末内の表示上の紐付けであり、本人認証の証明にはしない。
今回のクライアントには未共有のログイン資格情報や架空の認証APIを追加していない。

### PC担当の確認手順

1. 既存の人物IDを1つ用意し、上のPUTで3項目を変更する。
2. 同じIDのまま内容が変わり、人物数・顔特徴量・会話履歴が変わらないことを確認する。
3. 同じPUTを再送しても人物が増えないことを確認する。
4. Androidで名前・所属・自己紹介を編集して保存し、次の顔認識にも変更が反映されることを確認する。

現時点でAndroidはこの仕様のPUTを送れるが、実際のPCとの更新成功は未確認。
