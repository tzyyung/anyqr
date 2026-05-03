# 設計決策

每一條都是真實案例驅動的選擇，背景多半是「曾經做了相反的事，撞到問題」。

## 一個 App 不拆

電子發票功能很重（parser / lottery / OCR / sellers / paper-OCR…），佔了 ~60% 的程式碼。但 user **明確拒絕**把發票拆出去做專屬 App，理由：

- 一個 App 的初衷就是「不要切換」
- 「發票」就只是 7 個預設標籤之一，跟「用餐 / 搭車」並列
- 掃描器、tag、inbox 是底層共用，拆出去要不就重複實作要不就 IPC

→ 想要分類視圖 = 用 inbox 的 **filter chip**，不是分 App。

## 預設安全（單筆）vs 多筆 opt-in

舊版做過「自動配對時間視窗」（30 秒內掃到的算同一張）。實機跑下來常誤配 — 兩張不同的發票剛好近時間掃也被合併。

→ 改成**預設 chip 永遠擋住相機 = 強制單筆**，多筆要明確點「+繼續累積」才允許。手抖 / 同時掃到多張的副作用不會默默變成資料污染。

## 跨 session 收合（含紙本）

`mergeInvoicePairs` 最後一個 pass 用 `invoiceOf(row)` 把同 invoice number 的 row 摺成一列。`invoiceOf` 會嘗試三種來源：
- `parseLeft(rawText)?.invoiceNumber` (電子發票左 QR)
- `parseBarcodeInvoiceNumber(rawText)` (1D 條碼)
- `parsedData kind=paper && rawText.length == 10` → dashed form (紙本 OCR)

收合時保留最早 createdAt 的 row 為 primary，preference left QR > barcode > paper（資料最豐富的當主）。`allScanIds` 包含全部底層 scan，整張刪除照常運作。

## sessionId 是合併的唯一憑據

點 tag / 略過 觸發 `applySessionAndTag` 把整批的 scan 蓋上同一個 UUID。Inbox 渲染時：

1. **Pre-pass 0**：sessionId 非 null 的 group 一律合併（明確 user 操作）
2. **Pre-pass 1**：剩下的左 QR 用發票號碼 dedupe（同號保留最早一筆）
3. **Pre-pass 2**：右 QR 用 ±10 秒時間視窗 + 1D barcode 用 invoice number 強識別配對到對應左 QR

合併後產生的 `InboxRow.allScanIds` 包含**所有**底層 scan id，刪除 row 會整張 receipt 一起消失，不會留 orphan。

## CODE_39 嚴格 gate

CODE_39 沒有 check digit，ML Kit 會發出滑動中的部分讀取（前一秒讀「11502AB」，下一秒讀「11502AB1234567」）。原本每個都入庫 → 同一張 barcode 變成多筆假紀錄。

→ 對 CODE_39 強制要求通過 `parseBarcodeInvoiceNumber`（15 字 = 5 位期別 + 2 字母 + 8 位數字）。其他 1D barcode（EAN-13 等）保留照常入庫，因為它們有 check digit 比較可靠。

## ingest serialized by Mutex

兩個 frame 解到的 scan（如左 QR + 右 QR）launch 各自的 coroutine，suspend 在 Room DB 查詢時可能交錯：右 QR 看到左 QR 樂觀放入 `pendingBatchRaws` 的 anchor → 通過 anchor gate → 後來左 QR 的 DB 查回 duplicate 被 reject、移除自己 → 右 QR 卻已經 inserted → pending 變成孤兒右 QR + 左 QR 的 duplicate notice 同時可見。

→ ingest 整個路徑用 `Mutex.withLock` 序列化。所有 dedupe + DB 查詢 + insert + state update 對單一 scan 是原子的。Two scans → two sequential transactions。

## Session LRU cache for invoice numbers

`existsByInvoiceNumber` 每個 scan 都查 DB（5-20ms）。連續掃多張累積很慢。`android.util.LruCache<String, Boolean>(500)` 在 VM session 內記住所有 ingest 過的 invoice numbers — 命中直接判 duplicate skip DB；未命中走 DB，populate cache。重啟 / kill app 自然清空。`recentIngestedAt` 30 秒 map 仍保留作為更細粒度的 same-frame 防護。

## 跨 batch 30 秒 dedupe

掃完一批後 cooldown（預設 2 秒）結束，相機還對著同一張 → 又會掃進來。Within-batch dedupe 已 clear，會被當新 scan。

→ `recentIngestedAt: Map<dedupeKey, ms>` 記錄 30 秒內所有入庫過的 dedupeKey；對到的 raw 改靜默 drop + 跳「已掃過此 code」toast。

`dedupeKey` 不直接用 raw，先嘗試正規化：
- 左 QR → `left:${invoiceNumber}`
- 1D barcode → `barcode:${invoiceNumber}`
- 其他 → `raw:${rawText}`

這樣 ML Kit barcode 在不同 frame 的微差解碼也會 collapse 到同一 key。

## 放棄 ≠ 略過

| 動作 | sessionId | tag | 入庫 | recency |
|------|-----------|-----|------|---------|
| tag chip | 新建 | 套上 | ✓ | 保留 |
| 略過 | 新建 | 無 | ✓ | 保留 |
| 放棄 | — | — | **刪除** | **清除** |
| 離開頁面（auto-skip） | 新建 | 無 | ✓ | 保留 |

略過 = 「我懶得分類，但要存」；放棄 = 「掃錯了，當這事沒發生過，給我重來」。Recency 也清掉，使用者馬上能再掃同一張。

## URL 提示在 tag/略過 都顯示，auto-skip 不顯示

點 tag 顯示理所當然。但「略過」也要顯示 — user 可能不想分類但仍想開連結。`AUTO_SKIP_ON_LEAVE`（切到別的 tab）不顯示，因為 user 已經要走了。

## OCR 賣方名稱 — 自動建議，但**從不覆蓋**自定義名稱

掃到電子發票，sellerTaxId 在 `SellerEntity` 表沒有 name → trigger one-shot OCR → `extractStoreName(text)` heuristic → `SellerRepository.suggestNameIfAbsent` 寫入。

「IfAbsent」是兩段保險：

1. ScannerViewModel 進來前 `byTaxId` 確認沒名稱
2. Repository 寫入前再 check 一次

任何時候 user 在 inbox detail 或 「店家管理」改名 → 那個名字成為 canonical，不會被未來的 OCR 蓋掉。

如果 OCR 抓錯（user 看到「更正5」之類），救法：去店家管理刪掉那個 entry → 下次掃同統編會重新 OCR。delete dialog 文案明確告知這個救援路徑。

## extractStoreName 的 heuristic

從多次失敗中演化（每個規則都對應一個踩過的雷）：

1. **先找 labelled 行**（「店名：XXX」「公司名稱：YYY」）— 強訊號就用，不會再去猜
2. 否則 **top of receipt**（前 5 行）找第一個合理的
3. 排除：
   - 包含發票字彙（電子發票 / 證明聯 / 統一發票 / 收據 / 更正 / 感謝光臨…）
   - 包含 label 前綴（店名 / 公司名稱 等）— 不能在 fallback 裡又選回來
   - 含日期 token（年 / 月 / 期 + 數字）→ 排除「114年09-10月」
   - 含地址 token（路 / 街 / 巷 / 弄 / 號 / 樓 + 數字）
   - 數字佔比 > 50%
   - 沒有任何字母字元（純符號 / 純數字 / 純標點）
4. 長度 2~30
5. **允許數字與連字號** — 否則 7-ELEVEN / 85°C 都會被擋掉

過去版本（試過）：
- 「不能含數字 / 不能含 -」 → 擋掉 7-ELEVEN
- 把 「店家 / 公司」放進 contains-blacklist → 擋掉真實店名「真心店家小館」「XX 股份有限公司」

## 對獎邏輯：cascade tail-match across 3 頭獎號碼

每期 3 個頭獎號碼。對中規則「末 X 碼吻合對應 X-2 獎」(8→特別/特/頭, 7→二, 6→三, 5→四, 4→五, 3→六)。

原本實作 `forEach { winner -> firstOrNull match → return }`。如果 winner #1 末 4 碼吻合（NT$1000）就 return，永遠看不到 winner #2 末 7 碼吻合（NT$40000）。

→ 改成「跨 3 個 winner 找 longest tail，再對應獎金」。實際發生機率低（隨機 0.03%）但確實是 bug。

## 重複偵測（DuplicateDetector）vs 跨 batch dedupe

兩件事：

- **DuplicateDetector**：每個 tag 有自己的「重複視窗」（停用 / 1 分 / 5 分 / 30 分 / 永遠）。這是給「我每天打卡」這種使用情境 — 同一張卡今天打過了就不要再打。**目前主要在資料層暴露，scanner 流程沒主動呼叫**（現有 cross-batch dedupe 已涵蓋日常需求）。
- **30 秒跨 batch dedupe**：純技術防誤觸（cooldown 結束後鏡頭還對著同一張），全 app 一致 30 秒，user 不可調整。

## DB 是 destructive migration

`fallbackToDestructiveMigration()` — 任一 schema bump 都會 drop 整個 db 重建。User 明確說「個人用，丟資料 OK」。換來的好處：

- schema 演進零負擔，新 entity / 新 column 直接改
- 不必寫遷移測試
- 避免「升版踩到部分使用者沒乾淨遷移」的 production hellish bug

副作用：升版會清空 inbox。但 default tags 在每次 app 啟動 `seedDefaultsIfEmpty` 會 idempotent 重 seed，至少不會空空如也。

## INTERNET 權限的破例

原本立的原則是「沒有 INTERNET 權限，所有功能離線」。Lottery 對獎需要抓財政部 XML，user 明確 OK 破例。其他功能仍離線：OCR、解析、分類、匯出 CSV，全部本機。

## Vibrator API 直接呼叫

`View.performHapticFeedback(CONFIRM)` 在很多裝置會被系統「觸覺回饋」總開關擋掉，振動不會發生。改用 `VibratorManager` (Android 12+) / `Vibrator` 直接 vibrate 80ms — 設定頁的 toggle 才會真正起作用。需要 manifest `android.permission.VIBRATE`。

## 測試：try / finally + suspend cancelAndJoin

VM 在 init block launch 一個長期 collect job 監聽 tag changes。這個 job 不會自然結束。如果測試結束前不顯式 cancel → Robolectric 收 temp dir 時 Room 還在寫入 → temp dir 不空 → 後續測試 setMain 又跟還活著的 job 撞 → flaky。

→ 解法：

1. ScannerViewModel.closeForTest() 是 **suspend**，內部用 `cancelAndJoin()` 等 Room IO 結束
2. 每個 test 用 `vmTest { try { body } finally { vm.closeForTest(); db.close() } }` 模板，**確保 cleanup 在斷言失敗時也跑**

連跑 12 次都綠才算修好。

## 不做的事

- Notion / Google Sheets / webhook 整合 — out of scope
- 對獎結果快取 — 每次都打網路（資料量小）
- 多 tag UI（tag detail picker 替代）
- Widget / shortcuts UI（早期實驗後關閉）
- 內嵌 WebView 查財政部明細（user 暫時用不到）
