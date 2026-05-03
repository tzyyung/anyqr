# 架構

## 套件分層

```
tw.aidaris.anyqr/
├── data/
│   ├── db/             Room entities + DAOs (DB v4, destructive migration)
│   ├── decode/         BarcodeInput, ScanDecoder, ImageScanner, EInvoiceParser, InvoiceOcrService
│   ├── duplicate/      DuplicateDetector — tag-scoped 重複偵測
│   ├── encode/         QrEncoder, VCardBuilder
│   ├── export/         CsvExporter
│   ├── files/          ScanImageStore — 將圖片選取的圖檔複製進私有目錄
│   ├── lottery/        LotteryService（網路）+ matchInvoice（純函式）
│   ├── prefs/          SettingsStore (DataStore Preferences)
│   └── repo/           ScanRepository, TagRepository, SellerRepository
├── ui/
│   ├── inbox/          收件匣 + ScanDetailSheet + LotteryViewModel … 等
│   ├── mycard/         我的卡 (vCard)
│   ├── nav/            AnyQrNavGraph — Routes 集中
│   ├── scanner/        ScannerScreen + ScannerViewModel + ScannerController + TagPickerBar + BatchCompleteness
│   ├── sellers/        店家管理
│   ├── settings/       設定頁
│   ├── showqr/         把任一 scan / vCard 顯示成 QR
│   └── tags/           標籤管理 (列表 + 詳細)
├── di/                 Hilt modules
├── MainActivity.kt
└── AnyQrApplication.kt (@HiltAndroidApp)
```

## 關鍵類別

### `data/db/`

| 類別 | 角色 |
|------|------|
| `AnyQrDatabase` | Room v4，`fallbackToDestructiveMigration()` |
| `ScanEntity` | 主資料表。fields: id / rawText / format / parsedType / parsedData / note / imageUri / pinned / createdAt / **sessionId** |
| `TagEntity` | 標籤定義 |
| `ScanTagEntity` | scan↔tag 多對多 + via 紀錄 |
| `SellerEntity` | 統編 → 店家名稱（PK = taxId） |

### `data/decode/`

| 類別 | 角色 |
|------|------|
| `BarcodeInput` | 純資料：rawText / format / valueType / structured (Url/Email/Phone/Wifi/Geo/VCard) |
| `EInvoiceParser` | `parseLeft` / `parseRightItems` / `parseBarcodeInvoiceNumber` / `isEmptyRightQr` |
| `ScanDecoder` | ML Kit Barcode 常數 → 自家 ScanFormat enum + parsedDataJson |
| `ImageScanner` | 從 image URI 解 QR/Barcode |
| `InvoiceOcrService` | 從 image URI OCR 抓「字軌+8 位」 |

### `ui/scanner/`

| 類別 | 角色 |
|------|------|
| `ScannerViewModel` | **central state owner**。管 pending batch、completeness、cooldown、cross-batch dedupe、URL prompt、seller-OCR 提示。ingest 路徑由 `Mutex` 序列化避免 race。Session-wide LRU cache (500 entry) 加速 invoice number dedupe |
| `ScannerController` | CameraX 綁定、ML Kit Barcode + Chinese Text Recognizer、tap-to-focus、torch、zoom、`requestOneShotOcr()` |
| `ScannerScreen` | UI 組合：相機 PreviewView + 各種 overlay + chip bar + dialogs |
| `TagPickerBar` | chip 列：tag chips + 略過 + 放棄 + 繼續累積 |
| `BatchCompleteness(Analyzer)` | 純函式判斷 batch 完成度，回 status + label + suggestedTagName |
| `mapImageBoxToView` | 純函式：ML Kit 影像座標 → PreviewView 座標（FILL_CENTER） |

### `ui/inbox/`

| 類別 | 角色 |
|------|------|
| `InboxViewModel` | combine 5 個 Flow (scans/links/tags/selected/filter) → InboxUiState；`mergeInvoicePairs` (含跨 session 收合，認電子發票 / barcode / 紙本三種 invoice key) + `applyFilter` + `sectionByDay` (pinned 浮頂) |
| `InboxScreen` | LazyColumn + filter chip 列 + selection top bar |
| `ScanDetailSheet` | ModalBottomSheet — 依 scan 類型渲染不同卡片 |
| `SellerLookupViewModel` | observe taxId → SellerEntity name |

## 資料流：掃描一張電子發票

```
CameraX frame
   │
   ▼
ScannerController.onAnalyze
   │ (BarcodeScanning / TextRecognition)
   ▼
onBarcodes(List<DetectedBarcode>)
   │
   ▼
ScannerViewModel.onBarcodes
   │ - cooldown 檢查
   │ - CODE_39 strict gate
   │ - 30s recency dedupe
   │ - within-batch dedupe (pendingSeenRaws)
   ▼
ingest()
   │ insert ScanEntity (sessionId=null) → DB
   │ append to pendingScanIds + pendingBatchRaws + lastBoxes
   │ recomputeCompleteness()
   │ maybeTriggerSellerLookup → pendingSellerLookup
   │
   ▼
state flows out → ScannerScreen renders chip bar / boxes / banner
   │
   ▼ (user taps tag chip)
applyTagToBatch(tagId)
   │
   ▼
finishBatch(tagId, via)
   │ ScanRepository.applySessionAndTag — 一個 sessionId 蓋上整批
   │ url-detect → state.pendingUrlOpen
   │ startCooldownIfNeeded
   │ clear pendingScanIds / pendingSeenRaws / lastBoxes / pendingBatchRaws
   ▼
ScanRepository.applySessionAndTag (transaction)
   │ scanDao.setSessionForIds + scanTagDao.insert (per scan)
   │
   ▼
InboxViewModel.observeAll Flow emits new scans
   │
   ▼
mergeInvoicePairs collapses sessionId group → 1 InboxRow with allScanIds
   │
   ▼
applyFilter (current chip) → sectionByDay → InboxUiState.sections
```

## 資料流：跨 batch dedupe

```
ingest(raw)
  ↓
key = dedupeKey(raw)
  • parseLeft → "left:invoice_no"
  • parseBarcodeInvoiceNumber → "barcode:invoice_no"
  • else → "raw:rawText"
  ↓
recentIngestedAt[key] > now-30s?
  ├─ yes → state.duplicateNoticeAt = nanoTime → "已掃過此 code" toast
  └─ no  → 入庫
                ↓
            recentIngestedAt[key] = now
```

放棄 (`discardBatch`) 會把這幾個 raw 從 `recentIngestedAt` 移除 — 使用者明確說「丟掉重來」就允許馬上再掃。

## DI

`@HiltAndroidApp class AnyQrApplication`，所有 ViewModel / Repository / DAO 都用 constructor injection。Hilt module 在 `di/`：

- `DatabaseModule` 提供 Room db + DAOs
- `DataStoreModule` 提供 SettingsStore Preferences
- `ApplicationModule` 提供 ScanImageStore（注入 Application context）

ImageScanner / InvoiceOcrService / EInvoiceParser / ScanDecoder / LotteryService / *Repository 全部 `@Singleton @Inject constructor()` 自動 satisfy。

## Navigation

`ui/nav/AnyQrNavGraph.kt` 集中管理。底部 NavigationBar 4 個 tab：掃描 / 收件匣 / 標籤 / 我的卡。其他頁是子頁（pop back）：

- `settings`
- `sellers`
- `tag/{tagId}`
- `showqr/{scanId}` — 全螢幕，bottom bar 隱藏

deep link：`anyqr://tag/{tagId}`
