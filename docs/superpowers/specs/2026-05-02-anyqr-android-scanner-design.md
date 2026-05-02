# anyqr — Android QR scanner design

**Date:** 2026-05-02
**Status:** Draft for review
**Author:** anson + Claude

## Goal

A native Android QR / barcode scanner for personal use. The motivating use case:

> 平常生活中常會掃 QR：在外面吃飯點菜時掃、上課簽到時掃、看到海報時掃。掃完之後想知道「什麼時候、為了什麼事、掃到什麼」，最好掃完隨手選一下類別就歸納好了。

So anyqr is fundamentally a **personal scan diary + quick-access QR vault** organized by semantic category (用餐 / 搭車 / 上課 / 工作 / 收集 / 票卷 / ...). The product hypothesis is **integration over fragmentation**: today these jobs are split across the camera, a scanner app, a vCard app, the photo gallery, and a "tickets" folder somewhere. anyqr collapses them into one place where every QR a user cares about — past or future, scanned or shown — lives under a tag and is reachable in two or three taps.

The core capabilities:

- **Camera scan**: continuous live scanning. Detected → quick tag picker pops up at the bottom → tap one → done. One-tap categorization.
- **Image scan**: pick a QR image from device storage (someone sent it via LINE / saved screenshot / photo of a paper ticket) → decode → same tag picker → store. Single or multiple images at once. The original image is copied to app-private storage and linked to the scan, so it can be re-displayed later (see 票卷 use case below).
- **Show as QR**: any scan in the inbox can be re-displayed as a fullscreen QR for a machine to scan back (e.g., re-using a saved ticket / boarding pass). Defaults to a freshly regenerated clean QR; falls back to the saved original image if the regenerated one doesn't read.
- **Pin frequently-used QRs**: any scan can be pinned (`★`); pinned scans appear at the top of their tag's view. Combined with App Shortcuts (long-press app icon → top tags), the daily "show me my transit QR" loop is 3 taps from the launcher.
- **My Card**: a one-screen vCard generator (name / company / title / phone / email / website / address). Stores one personal card; tap to show fullscreen for others to scan; export as PNG for sharing in chat apps.
- **(Stretch) Share-in**: register share intent so other apps can "share image to anyqr" for decoding.
- Skip the picker → scan goes into "未分類" inbox; tag later in batch.
- Wrong tag? Long-press in Inbox to fix.
- Each scan auto-captures **time** and the QR content; **note** can be added in Inbox later. Each tag has an optional **note template** that fills as a starting skeleton (e.g., 用餐 template: `店名:\n地點:\n點了:\n評價:`; 上課: `課程:\n分數:\n心得:`), so notes stay roughly consistent without forcing structured fields.
- Per-tag duplicate detection (warn if same QR scanned for the same tag within configurable window).
- Browse by date or by tag; export to CSV.

Secondary goal: learn modern Android (Kotlin, Compose, CameraX, ML Kit, Room) — but **results first, learning retroactively from working code**.

## Approach: greenfield with reference projects

Build from scratch with a modern stack, but actively read mature open-source scanners to learn patterns and avoid mistakes:

- **[markusfisch/BinaryEye](https://github.com/markusfisch/BinaryEye)** (MIT, 2.1k★) — read for: CameraX setup, ZXing-C++ binding (we use ML Kit instead but the camera plumbing is similar), Room migrations, scanner Fragment / overlay layout, audio feedback, history list, scan-from-image.
- **[wewewe718/QrAndBarcodeScanner](https://github.com/wewewe718/QrAndBarcodeScanner)** (Unlicense, 841★) — read for: history UI, settings structure.

Reference, don't copy-paste. Both are MIT/public-domain so attributing in `THIRD_PARTY.md` and copying small snippets is legally fine, but we write our own code primarily so we actually learn.

## Non-goals

- Public Play Store / F-Droid release in v1 (sideload signed APK; could revisit later).
- Multi-user / cross-device sync.
- A general-purpose QR generator UI (text/URL/Wi-Fi/etc.). Generation **is** in scope but only for two specific flows: (a) regenerating a previously-scanned code for display, and (b) the My Card vCard. No "create arbitrary QR" form.
- Cloud integrations (Google Sheets, Notion, webhooks). Data leaves the device only via explicit user-initiated CSV export.
- Background scanning / scheduled scans.
- URL-based auto-categorization (menu URLs are unreliable; a one-tap tag pick is faster and clearer).

## Core mental model

**Categorical Tags + Per-Scan Picker.**

- A small set of semantic tags (用餐 / 上課 / 工作 / 收集 / ...) — user-editable, seeded with sensible defaults on first run.
- Each scan triggers a quick bottom tag picker; tap a chip = categorized; ignore = goes to 未分類; long-press a chip = also pin it as active.
- Optional "active tag" mode for situations where the same tag would apply to many scans in a row (event check-in, all-day class). Auto-applies + skips the picker.
- Duplicate detection scoped to a tag's window (warn if same QR scanned within the same tag inside the configured window).

This serves the dining log (scan menu → tap [用餐]), event check-in (long-press [報到] once → continuous), opportunistic collection (scan → tap [收集] or skip → tag later), and class signin (long-press [上課] → continuous).

## Tech stack

- **Language / UI:** Kotlin, Jetpack Compose, Material 3
- **Camera / decode:** CameraX, ML Kit Barcode Scanning (on-device, no network)
- **QR generation:** `com.google.zxing:core` (pure Java, on-device) — used for re-display and My Card only
- **Persistence:** Room (entities), DataStore Preferences (active tag id, settings, My Card profile)
- **Image storage:** app-private files dir for scan-source image copies; URI stored in `Scan.image_uri`
- **DI:** Hilt
- **Min SDK:** 33 (Android 13). Single user, single device on Android 15 — no need to support legacy. Buys native PhotoPicker, predictive back, no compat shims.
- **Target SDK:** 35 (Android 15)
- **Build:** Gradle Kotlin DSL, version catalogs

The app makes **no network requests** in v1. No `INTERNET` permission requested.

## Architecture

Single-activity app, Compose Navigation. MVVM with three layers:

- **presentation** — Composables + ViewModels exposing `StateFlow<UiState>`
- **domain** — Use cases (introduced only when logic is shared across ViewModels)
- **data** — Repositories, Room DAOs, DataStore

## Data model (Room)

```
Scan
  id           : UUID (PK)
  raw_text     : String
  format       : Enum (QR_CODE, EAN_13, CODE_128, AZTEC, ...) -- ML Kit barcode format
  parsed_type  : Enum (URL, VCARD, WIFI, EMAIL, PHONE, GEO, TEXT, TICKET_TOKEN, ...)
  parsed_data  : String? (JSON; structured fields per type)
  note         : String?
  image_uri    : String?       -- app-private file URI for the source image (image-scan path always; camera-scan path optional)
  pinned       : Boolean       -- pinned scans surface at the top of their tag's view
  created_at   : Instant

Tag
  id                       : UUID (PK)
  name                     : String UNIQUE
  color                    : Int (ARGB)
  duplicate_window_seconds : Int        -- 0 = never warn; -1 = always warn (any time within tag); >0 = sliding window seconds
  note_template            : String?    -- skeleton text inserted into a new scan's note when user opens the editor; nullable = no template
  created_at               : Instant

ScanTag (junction)
  scan_id     : UUID (FK Scan)
  tag_id      : UUID (FK Tag)
  applied_at  : Instant
  applied_via : Enum (PICKER_AT_SCAN, AUTO_ACTIVE, MANUAL_BATCH)
  PRIMARY KEY (scan_id, tag_id)
```

Active tag id lives in DataStore, not in the DB. On first launch, four default tags are seeded with note templates:

| Tag | Template |
|---|---|
| 用餐 | `店名:\n地點:\n點了:\n評價:` |
| 搭車 | `路線/工具:\n備註:` |
| 上課 | `課程:\n分數:\n心得:` |
| 工作 | `內容:\n結果:` |
| 收集 | `來源:\n備註:` |
| 票卷 | `用途:\n地點:\n日期時間:\n座位:` |

User can rename / delete / add tags, and edit each tag's `note_template` from the tag detail screen.

## Components

| Component | Responsibility |
|---|---|
| `ScannerController` | CameraX setup, preview binding, ImageAnalysis pipeline, torch / focus controls |
| `ImageScanner` | Decodes a static `Uri` (or list of `Uri`s) from PhotoPicker / share intent via ML Kit's `InputImage.fromFilePath`; copies source image to app-private storage; emits the same `ParsedScan` events as camera flow |
| `ScanDecoder` | Wraps ML Kit `BarcodeScanner`; converts `Barcode` → typed `ParsedScan` |
| `DuplicateDetector` | Given `(raw_text, tag_id)`, queries `ScanTag` + tag's `duplicate_window_seconds` to decide if duplicate |
| `ScanRepository` | CRUD for scans + tags + scan-tag links; date-grouped query for Inbox; manages associated image files |
| `TagRepository` | CRUD for tags |
| `Exporter` | Produces CSV byte stream from a query result; writes via SAF `OutputStream` |
| `QrEncoder` | Wraps ZXing core; generates a `Bitmap` QR for given `raw_text` (and format hint when relevant) |
| `MyCardStore` | Reads / writes My Card profile (DataStore); produces vCard 3.0 text for `QrEncoder` |

## Screens (Compose Navigation)

Bottom nav (4 destinations): **Scanner**, **Inbox**, **Tags**, **My Card**. A settings icon in the top app bar opens Settings. **Show as QR** is a fullscreen overlay reachable from any scan in Inbox or from My Card.

### Scanner

- Full-screen CameraX preview.
- Top right: **torch toggle** + **gallery icon** (open PhotoPicker for image scan, multi-select allowed).
- Optional top-left: **active tag chip** (advanced; only shown if user has enabled it). When set, auto-tags incoming scans without showing the picker. Designed for situations like fast event check-in where you'd otherwise tap the same tag 50 times in a row.
- On detect (camera or image), default flow:
  - Beep + green edge flash.
  - Bottom **tag picker bar** slides up: horizontal scrollable chips of all tags, plus `[+ 新 tag]` and `[略過]`. Auto-dismisses after ~4 seconds (= 略過 = goes to 未分類).
  - Tap a chip → that scan is tagged; bar dismisses; ready for next scan.
  - Long-press a chip → that scan is tagged AND that tag becomes the new active tag for sticky use.
- Duplicate detection runs once a tag is selected (or with active tag): red double-beep + amber snackbar `"Already scanned X minutes ago in <tag>"`.
- Note can be added later in Inbox; not part of scan flow (would slow it down).
- Bottom counter shows `"Today: 8 scans"` (date-bound). Tap → jumps to Inbox today.

### Inbox

- Reverse-chronological list, **grouped by date** (sticky headers: 今天 / 昨天 / 5/1 / 4/28 / ...).
- Each row: type icon, truncated content **or note (if present, prefer the note since it's what the user wrote)**, tag chips, time-of-day.
- Tap row → detail bottom sheet (full content, copy, open URL, **edit note**, **show as QR**, **pin/unpin**, delete). Edit-note opens a multi-line text field; if the scan's primary tag has a `note_template` and the note is empty, the template is pre-filled (one tap to clear).
- Pinned scans show a `★` in the row.
- Long-press → multi-select toolbar: **Add tag**, **Remove tag**, **Delete**, **Export selected**.
- Filters at top: search (raw_text or note contains), filter by tag, filter by parsed_type, date range.

### Tags

- List of tags with name, color dot, scan count, last-scanned date.
- Tap tag → **tag detail** screen with two sections: **★ 已釘選** (pinned scans, large rows with thumbnail + tap-to-Show-as-QR shortcut) and **最近** (date-grouped recent scans). Plus actions: **Set active**, **Export all**, **Rename**, **Delete**, **Edit dedup window**, **Edit note template**.
- FAB: **New tag**.

### App shortcuts (long-press app icon)

- Up to 4 dynamic shortcuts, populated with the user's most-used tags (by scan count over the last 30 days).
- Tapping a shortcut deep-links to that tag's detail screen, pinned section visible.
- Refreshed in the background on every scan write.

### My Card

- Single form: 姓名 / 公司 / 職稱 / 電話 / Email / 網址 / 地址.
- Persisted to DataStore. Editable any time.
- Big "Show" button at the bottom → opens **Show as QR** with the generated vCard 3.0 payload.
- Overflow: **Save as PNG** (writes a 1024×1024 PNG via SAF for sharing in chat apps).

### Show as QR (fullscreen overlay)

- Reached from a scan's detail sheet OR from My Card.
- Background black, QR centered, brightness boosted to max, screen-on flag set, status/nav bars hidden.
- Bottom toggle (when applicable): **重新產生** (default) ↔ **顯示原圖** (only enabled if `image_uri` exists).
- Top right: copy raw text, share, close.

### Settings

- Default duplicate window for new tags.
- Clear all data (with confirmation; warns about saved scan images).
- About / open-source licenses (auto-generated from dependencies + manual `THIRD_PARTY.md` for reference projects).

## CSV export

- Triggered from Inbox multi-select or Tag detail.
- Uses `ACTION_CREATE_DOCUMENT` (SAF) → user picks destination.
- Header: `timestamp,format,parsed_type,raw_text,note,tags`. Tags joined by `|`. Field-level escaping per RFC 4180.
- Off main thread; small progress indicator for large exports.

JSON export is deferred — CSV covers the dining-log review use case (spreadsheets, drag into Notion, etc.).

## Error handling

| Surface | Failure | Behavior |
|---|---|---|
| Scanner | Camera permission denied | Full-screen rationale + "Open Settings" button |
| Scanner | ML Kit decode error (camera) | Silent retry (frame-level errors are common and noisy) |
| Image scan | No barcode found in image | Snackbar `"圖片中找不到 QR / barcode"`, dismiss picker |
| Image scan | Multiple barcodes in image | Decode all; each becomes a separate scan, all share the next tag pick |
| Image scan | Image read fails (corrupt / unsupported) | Skip that file; snackbar lists how many succeeded |
| Tag rename | Name collision | Inline form error, no save |
| Tag delete with scans attached | — | Confirmation showing affected count; remove ScanTag rows but keep underlying scans |
| Active tag deleted while in use | — | Auto-clear active-tag preference on next read |
| Inbox / Tags | Room write fails | Snackbar + log; effectively impossible on local DB |
| Export | SAF write fails | Snackbar with error message |
| Export | User cancels SAF picker | Silent return |
| Show as QR | Regenerated QR fails (raw text not encodable as standard QR) | Auto-fallback to original image if available; else snackbar `"無法重新顯示，沒有原圖可用"` |
| Show as QR | No `image_uri` AND regen fails | Disable the screen; show error |
| My Card | Empty card → tap Show | Form validation: at least 姓名 required; otherwise dialog `"請至少填入姓名"` |
| Image storage | App-private dir write fails (disk full) | Save scan record without image; snackbar `"圖片儲存失敗，僅保留 QR 內容"` |

## Testing strategy

| Layer | Approach |
|---|---|
| `ScanDecoder` | Unit tests with hand-crafted `Barcode` test doubles for each parsed_type |
| `DuplicateDetector` | Unit tests with in-memory clock and fake `ScanTag` entries |
| `Exporter` | Unit tests asserting CSV byte output (RFC 4180 escaping cases) |
| `QrEncoder` | Unit tests on bitmap dimensions + decode-roundtrip (encode then ML Kit decode → same content) |
| `MyCardStore` vCard generation | Unit tests asserting RFC vCard 3.0 escaping for fields with special chars |
| Repositories | Integration tests against in-memory Room |
| ViewModels | Test with fake repositories; assert StateFlow emissions via Turbine |
| `ScannerController`, `ImageScanner`, ML Kit integration | Manual QA — instrumented integration not worth the effort at v1 |

## Implementation order (MVP-first)

Each step lands a working build on the device. Sequence designed so the dining-log loop is usable at step 4, and each subsequent step adds one self-contained capability.

1. **Scaffold** — Compose project, Hilt, Room, CameraX, ML Kit dependencies; one `Scanner` screen showing camera preview.
2. **Decode + insert** — wire ML Kit, store every scan into Room with timestamp; transient snackbar with content. (No tags yet.) Already useful: scan menu QRs, they get logged.
3. **Inbox screen** — list of scans, date-grouped (sticky headers 今天 / 昨天 / 5/1 / ...). Read-only.
4. **Note editing** — tap a scan in Inbox, edit note in bottom sheet (multi-line) → core dining-log loop complete.
5. **Tags** — Tag CRUD screen; seed defaults (用餐 / 上課 / 工作 / 收集 / 票卷) with note templates; tag detail allows editing template.
6. **Tag picker on Scanner** — bottom chip bar appears after each detect; tap to tag; auto-dismiss → 未分類. Long-press chip = set active tag.
7. **Image scan + image storage** — gallery icon → PhotoPicker → decode 1 or N images → tag picker. Source image copied to app-private dir; URI saved on `Scan`.
8. **Duplicate detection** — per-tag window, edge flash + distinct beep on dupes.
9. **CSV export** — Inbox multi-select + tag-scoped export via SAF.
10. **Show as QR** — ZXing dependency; fullscreen overlay reachable from scan detail; brightness max, regenerated QR + 顯示原圖 toggle. Covers the ticket re-display use case.
11. **Pin + Tag detail** — `pinned` field on Scan; pin/unpin in detail sheet; tag detail screen with ★ 已釘選 + 最近 sections.
12. **App shortcuts** — dynamic shortcuts API; top tags surface from launcher long-press; deep link to tag detail. The 搭車 daily loop now works end-to-end (long-press icon → 搭車 → tap pinned → Show as QR).
13. **My Card** — fourth bottom nav; vCard form + DataStore persistence; uses Show-as-QR overlay; **Save as PNG** via SAF.
14. **Filters polish** — search, filter by tag/type, date range; per-tag actions menu.
15. **App polish** — settings (default dedup window, clear data), app icon, app name, 繁中 strings sweep.
16. **(Stretch) Share-in intent** — register `ACTION_SEND` with image MIME so other apps can share to anyqr for decoding.

## Open questions

None blocking v1. Items deferred:

- **Full backup / restore.** v1 relies on Android Auto Backup (4GB on Android 13+, scoped to private files) + manual CSV export. If data-loss risk shows up in real use, v2 adds a zip export/import that bundles the Room DB + image dir.
- **App lock (PIN / fingerprint).** Not in v1. Self-contained add later via `androidx.biometric` + a "Require unlock" toggle in Settings.
- **Multi-format prioritization** when several barcodes appear in one frame.
- **Localization.** Strings file structure supports multiple locales; only 繁中 ships in v1.
- **Time budget.** Plan assumes evenings over ~1–2 weeks; each implementation step is independently shippable, so partial completion still leaves a usable app.

## Out of scope (explicitly)

- Cloud sync between devices
- Google Sheets / Notion / Airtable / webhook integrations (clean re-add path: a `SyncQueueEntry` table + per-tag destination + WorkManager worker; not in v1)
- General-purpose QR generator UI (only re-display + My Card vCard are generated)
- Public release of the app
- Widget / quick-tile entry points
- Wearable companion
- URL-based restaurant auto-detection
- OCR of physical tickets (only QR / barcode decode)
- Encrypted ticket payload special handling — if a code doesn't re-display correctly via regenerated QR, user falls back to original image

## Reference reading plan (retroactive learning)

Once the MVP runs, read these to deepen understanding:

- **BinaryEye `app/src/main/kotlin/.../fragment/scanner/`** — how a mature scanner overlay is structured.
- **BinaryEye `database/`** — Room schema + migration patterns at scale.
- **BinaryEye `io/`** — how scan data export is structured.
- **BinaryEye `media/`** — audio feedback for scans (compare with our implementation).

These are not implementation tasks; they are curiosity-driven post-MVP study.
