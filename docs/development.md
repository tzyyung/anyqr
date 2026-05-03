# 開發指南

## 環境

- Android SDK 33+（min SDK = 33）
- Java 17（Gradle JVM）
- Kotlin 1.9+
- 有實機或 emulator（Robolectric 跑單元測試不需要 emulator）

## 常用指令

```bash
export ANDROID_HOME=$HOME/Library/Android/sdk  # adjust for your platform

# 編譯 + 執行所有單元測試
./gradlew :app:assembleDebug :app:testDebugUnitTest

# 只跑某個測試類別
./gradlew :app:testDebugUnitTest --tests "tw.aidaris.anyqr.ui.scanner.ExtractStoreNameTest"

# 安裝到實機並啟動
$ANDROID_HOME/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
$ANDROID_HOME/platform-tools/adb shell am start -n tw.aidaris.anyqr/.MainActivity

# 看 log（依 tag）
$ANDROID_HOME/platform-tools/adb logcat anyqr.decode:D anyqr.focus:D *:S

# 撈 DB 看 raw 資料（debug only — release build 不允許）
$ANDROID_HOME/platform-tools/adb exec-out "run-as tw.aidaris.anyqr cat /data/data/tw.aidaris.anyqr/databases/anyqr.db" > /tmp/anyqr.db
sqlite3 /tmp/anyqr.db "SELECT id, hex(rawText) FROM scans;"

# 截圖
$ANDROID_HOME/platform-tools/adb exec-out screencap -p > /tmp/anyqr-screen.png
```

## 測試慣例

### 純函式 / pure logic

直接放 `app/src/test/kotlin/...`，無 framework 依賴。

範例：`EInvoiceParserTest`、`LotteryMatchTest`、`ExtractStoreNameTest`、`BatchCompletenessTest`。

### Robolectric + Room

Annotate `@RunWith(RobolectricTestRunner::class) @Config(manifest = Config.NONE, sdk = [33])`。

DB 用 `Room.inMemoryDatabaseBuilder(...).allowMainThreadQueries().build()`。

### ViewModel 測試（critical）

ViewModel 通常在 `init { viewModelScope.launch { someFlow.collect { ... } } }` 啟動長期 collect。如果不顯式 cancel，Robolectric 拆 temp dir 時 Room IO 還在跑 → 不穩定。

**模板**（看 `ScannerViewModelTest`）：

```kotlin
@Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
@After fun tearDown() { Dispatchers.resetMain() }

private fun vmTest(body: suspend (VM, Repo, AnyQrDatabase) -> Unit) = runTest {
    val (vm, repo, db) = newVm()
    try {
        body(vm, repo, db)
    } finally {
        vm.closeForTest()  // suspend; cancelAndJoin 內部 jobs
        db.close()
    }
}
```

VM 端要：

1. 把 long-running collect 存成 property（`val tagsCollectJob = viewModelScope.launch { ... }`）
2. 加一個 `@VisibleForTesting suspend fun closeForTest()` 用 `cancelAndJoin()` 等所有 job 結束

**為什麼 Unconfined 而不是 Standard**：StandardTestDispatcher 等於把 dispatch 都排到 testScheduler，Room IO 不會自動跟進；Unconfined 讓 launch 的 continuation 立刻在原 thread 跑，跟 Room 的 IO thread 配合得比較好。`awaitPendingCount` helper 用 `withTimeoutOrNull(2_000) { while (...) yield() }` 輪詢實際 state。

### Compose 測試

目前沒有 instrumented test。UI 改動主要靠人在實機驗證 + 截圖。

## 資料庫遷移政策

`fallbackToDestructiveMigration()` — 任何 schema 改動都直接 drop。

新增 entity / column 的步驟：

1. 改 `*Entity.kt` 加欄位 / 改 PK / 改 index
2. `AnyQrDatabase` 的 `version` 數字 +1
3. 不要寫 Migration（用不到）
4. 重建 APK 安裝即可（會自動清空資料庫，重 seed default tags）

User 已明確同意「個人用，丟資料 OK」這個取捨。

## 權限

Manifest（`app/src/main/AndroidManifest.xml`）：

| 權限 | 用途 |
|------|------|
| `CAMERA` | 掃描 |
| `INTERNET` | 對獎抓財政部 XML |
| `VIBRATE` | 完成回饋（user opt-in） |

`<uses-feature android:name="android.hardware.camera.any" android:required="false" />` — 沒相機的裝置可以裝（圖片選取仍可用）。

## 常見 pitfalls

### CameraX 綁定後 zoom range 不會立即就緒

`camera.cameraInfo.zoomState.value` 在 bind 後幾百 ms 才會 populate。不要在 bind 完馬上讀，要 poll 或用 LiveData observer。

我用的方法（看 `ScannerScreen` 的 `LaunchedEffect(hasPermission)`）：

```kotlin
repeat(20) {
    controller.zoomRange()?.let { zoomRange = it; return@LaunchedEffect }
    delay(200)
}
```

### ML Kit Barcode boundingBox 已經被旋轉

`InputImage.fromMediaImage(media, rotation)` 會把座標系轉到「直立」（per ML Kit docs）。所以 `mapImageBoxToView` 只要處理 FILL_CENTER scale + crop offset，**不要再轉一次旋轉**。曾經 double-rotate 過，框跑到左上角。

### performHapticFeedback 不可靠

很多裝置會被系統「觸覺回饋」總開關擋掉。改用 `Vibrator` 直接 `vibrate(VibrationEffect.createOneShot(...))`。

### Compose pointerInput 多層會吃事件

掃描畫面有 tap-to-focus + pinch-to-zoom + 上面還有相機 PreviewView。Compose 多個 `pointerInput` 會根據 z-order 分發，常常 pinch 被 tap 吃掉。

→ 寧可把 pinch 換成顯式按鈕（chip 列）也不要靠手勢猜誰先誰後。

### Tap-to-focus 在 PreviewView 上不能直接綁

`PreviewView` 自己會吃 touch event。要在它上面疊一個透明 `Box(Modifier.fillMaxSize().pointerInput { detectTapGestures { ... } })` 才會收到。

### Robolectric 測試之間的 Dispatchers.Main 競爭

`@After Dispatchers.resetMain()` 與下一個 test 的 `@Before Dispatchers.setMain(...)` 中間，如果上個 test 的 collect job 還活著就會撞「Main is used concurrently」。**永遠用 `try / finally + closeForTest`**。

## Git 流程

- main branch 直接 commit（個人用 repo）
- commit message 用 conventional：`feat(scope):` / `fix(scope):` / `refactor(scope):` / `chore(scope):` / `docs(scope):` / `test:` 開頭
- 每次 commit 都附 `Co-Authored-By: Claude Opus 4.7 (1M context) <noreply@anthropic.com>`
- 不 force push、不 amend 已 push 的 commit
