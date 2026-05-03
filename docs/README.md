# 任意碼 (anyqr)

個人用 Android QR / Barcode 掃描 App。一個 App 處理多種日常掃描場景：用餐紀錄、交通票券、紙本票證、電子發票、URL、WiFi、聯絡人 vCard …等。

- **Package**：`tw.aidaris.anyqr`
- **App name**（launcher 顯示）：任意碼
- **Code repo**：local checkout
- **Stack**：Kotlin · Jetpack Compose · Material 3 · Hilt · CameraX · ML Kit (Barcode + Chinese Text) · Room · DataStore
- **min SDK 33 / target 35**

## 設計核心

不是「分功能的多個 App」，而是「一個掃描器 + 一個收件匣 + 標籤系統」。所有掃描都進同一個 inbox，後續用 **tag** 區分用途（用餐 / 搭車 / 上課 / 工作 / 收集 / 票卷 / 發票），用 **filter chip** 收斂視圖，用 **detail sheet** 看細節。

電子發票是其中最重的一類，因此額外做了 OCR、店家辨識、對獎這些深功能 — 但它仍然只是一個 tag，不獨立出去。

## 文檔索引

| 文件 | 內容 |
|------|------|
| [features.md](features.md) | 從使用者視角看每個功能 |
| [architecture.md](architecture.md) | 程式碼分層、模組與資料流 |
| [design-decisions.md](design-decisions.md) | 非顯而易見的設計選擇與背後原因 |
| [einvoice.md](einvoice.md) | 台灣電子發票格式、barcode、對獎規則 |
| [development.md](development.md) | 編譯、執行、測試、注意事項 |

## 進度狀態

~93 commits（截至 2026-05-03）。所有功能可在實機運作，67 個單元測試全綠。Spec 與 Plan 仍存於 `docs/superpowers/`，但 UX 已經演進過，本資料夾的文件才是 source of truth。
