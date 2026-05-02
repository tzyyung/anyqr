# anyqr — Android QR scanner design

**Date:** 2026-05-02
**Status:** Draft for review
**Author:** anson + Claude

## Goal

A native Android QR / barcode scanner for personal use, built around three usage modes: **fast event check-in** (continuous, with duplicate warnings), **opportunistic data collection** (scan posters, business cards, products on the go), and **batch organization** (categorize and export afterwards). Secondary goal is to learn modern Android (Kotlin, Jetpack Compose, CameraX, ML Kit).

## Non-goals

- Public Play Store release in v1 (architecture should not preclude it later, but no privacy policy / OAuth verification work now).
- Multi-user / sync across devices.
- QR code **generation**.
- Cloud integrations of any kind in v1 (no Google Sheets, no Notion, no webhooks). Data leaves the device only via explicit user-initiated export.
- Background scanning / scheduled scans.

## Core mental model

**Inbox + Active Tag.**

- Every scan lands in a single chronological inbox.
- An optional "active tag" auto-attaches to incoming scans. With no active tag, scans are unlabeled and can be tagged in batch later.
- Duplicate detection is scoped to the active tag's window (e.g., "warn if same content scanned within this tag in the last 5 minutes" or "ever within this tag").

This satisfies both the fast-check-in pattern (set active tag, scan continuously, dupe warnings) and the opportunistic-collection pattern (no active tag, scan freely, organize in inbox later).

## Tech stack

- **Language / UI:** Kotlin, Jetpack Compose, Material 3
- **Camera / decode:** CameraX, ML Kit Barcode Scanning (on-device, no network)
- **Persistence:** Room (entities), DataStore Preferences (active tag id, settings)
- **DI:** Hilt
- **Min SDK:** 26 (Android 8.0)
- **Target SDK:** 35 (Android 15)
- **Build:** Gradle Kotlin DSL, version catalogs

The app makes **no network requests** in v1. No `INTERNET` permission requested.

Single app module to start; consider modularization (`:core:data`, `:core:ui`, `:feature:scanner`, etc.) only if module count grows beyond what one screen can hold.

## Architecture

Single-activity app, Compose Navigation. MVVM with three layers:

- **presentation** — Composables + ViewModels exposing `StateFlow<UiState>` and accepting events
- **domain** — Use cases (introduced only when logic is shared across ViewModels)
- **data** — Repositories, Room DAOs, DataStore

Side effects (camera, IO) live behind interfaces in `data` so ViewModels remain test-friendly.

## Data model (Room)

```
Scan
  id           : UUID (PK)
  raw_text     : String
  format       : Enum (QR_CODE, EAN_13, CODE_128, ...)        -- ML Kit barcode format
  parsed_type  : Enum (URL, VCARD, WIFI, EMAIL, PHONE, GEO, TEXT)
  parsed_data  : String? (JSON; structured fields per type)
  note         : String?
  created_at   : Instant

Tag
  id                       : UUID (PK)
  name                     : String UNIQUE
  color                    : Int (ARGB)
  duplicate_window_seconds : Int        -- 0 = never warn; -1 = always warn (any time within tag); >0 = sliding window seconds
  created_at               : Instant

ScanTag (junction)
  scan_id     : UUID (FK Scan)
  tag_id      : UUID (FK Tag)
  applied_at  : Instant
  applied_via : Enum (AUTO_ACTIVE, MANUAL_BATCH)
  PRIMARY KEY (scan_id, tag_id)
```

Active tag id is **not** in the DB; it lives in DataStore.

## Components

| Component | Responsibility |
|---|---|
| `ScannerController` | CameraX setup, preview binding, ImageAnalysis pipeline, torch / focus controls |
| `ScanDecoder` | Wraps ML Kit `BarcodeScanner`; converts `Barcode` → typed `ParsedScan` (URL, vCard, Wi-Fi, etc.) |
| `DuplicateDetector` | Given `(raw_text, active_tag_id)`, queries `ScanTag` + tag's `duplicate_window_seconds` to decide if this is a duplicate |
| `ScanRepository` | CRUD for scans + tags + scan-tag links |
| `TagRepository` | CRUD for tags, active-tag preference accessor |
| `Exporter` | Produces CSV / JSON byte streams from a query result; writes via SAF `OutputStream` |

## Screens (Compose Navigation)

Bottom nav with three destinations: **Scanner**, **Inbox**, **Tags**. A settings icon in the top app bar (visible on every destination) opens a Settings screen.

### Scanner

- Full-screen CameraX preview.
- Top bar: tag chip showing `Active: <tag name>` or `Active: 無`. Tap → bottom sheet to switch / create / clear active tag.
- Top right: torch toggle.
- On detect:
  - Beep + green edge flash + brief toast with truncated content.
  - If duplicate (per active tag's window): red double-beep + amber toast `"Already scanned X minutes ago in <tag>"`.
  - No modal, no confirmation. Continuous scanning.
- Bottom: small counter `"This session: 23 scans (2 dupes)"`. Resets when active tag changes.

### Inbox

- Reverse-chronological list of scans.
- Each row: type icon, truncated content, tag chips, timestamp.
- Tap row → detail bottom sheet (full content, copy, open URL, edit note, delete).
- Long-press → multi-select toolbar: **Add tag**, **Remove tag**, **Delete**, **Export selected**.
- Filters: search box (raw_text contains), filter by tag, filter by parsed_type.

### Tags

- List of tags: name, color dot, scan count.
- Tap tag → tag detail (filtered scan list + actions: **Set active**, **Export all**, **Rename**, **Delete**).
- FAB: **New tag**.

### Settings

- Default duplicate window for new tags.
- Clear all data (with confirmation).
- About / open-source licenses.

## Integrations

### CSV / JSON export

- Triggered from Inbox multi-select or Tag detail.
- Uses `ACTION_CREATE_DOCUMENT` (SAF) → user picks destination.
- CSV header: `timestamp,format,parsed_type,raw_text,note,tags`. Tags joined by `|`. Field-level escaping follows RFC 4180 (fields containing `,`, `"`, or newlines are wrapped in `"` with embedded `"` doubled).
- JSON: array of scan objects, each containing tags as nested array.
- All export work happens off the main thread; user sees a small progress indicator for large exports.

That's it for v1. Sharing via Android Share Sheet, Google Sheets sync, and webhook integrations are deferred.

## Error handling

| Surface | Failure | Behavior |
|---|---|---|
| Scanner | Camera permission denied | Full-screen rationale + "Open Settings" button |
| Scanner | ML Kit decode error | Silent retry (frame-level errors are common and noisy) |
| Inbox / Tags | Room write fails | Toast + log; should be effectively impossible on local DB |
| Export | SAF write fails | Toast with error message |
| Export | User cancels SAF picker | Silent return |

## Testing strategy

| Layer | Approach |
|---|---|
| `ScanDecoder` | Unit tests with hand-crafted `Barcode` test doubles for each parsed_type |
| `DuplicateDetector` | Unit tests with in-memory clock, fake `ScanTag` entries |
| `Exporter` | Unit tests asserting CSV / JSON byte output |
| Repositories | Integration tests against in-memory Room |
| ViewModels | Test with fake repositories; assert StateFlow emissions via Turbine |
| `ScannerController` (CameraX + ML Kit integration) | Manual QA — instrumented integration is not worth the effort at v1 scope |

## Open questions

None blocking v1. Items deferred:

- Backup / restore (Android Auto Backup is on by default and may be sufficient for personal use; revisit if data loss reports happen).
- Multi-format prioritization when multiple barcodes are present in a single frame.
- Localization. Project will be set up with a strings file structure that supports multiple locales, but only 繁中 strings are shipped in v1.

## Out of scope (explicitly)

- Cloud sync between user's own devices
- Google Sheets / Notion / Airtable / webhook integrations (deferred; clean re-add path is a `SyncQueueEntry` table + a per-tag destination config + a WorkManager worker)
- Barcode generation
- Scan history sharing between users
- Widget / quick-tile entry points
- Wearable companion
