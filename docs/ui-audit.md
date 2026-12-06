# Zhop UI pass 1 — 2026-12-06

**Device:** Note 20 Ultra (`SM-N986B`, Android 13, 1080×2316, 120 Hz panel), debug build.
**Scope:** fleet home, every printer tab for a Moonraker and a Bambu printer, Settings, Add printer, Edit printer, group/backup dialogs, file actions menu, loading states.

## What was captured

- Fleet home: top, mid-scroll, bottom.
- Voron: Overview, Controls, Files, Jobs, Console; file overflow menu.
- Multi-Mini: Overview, Controls, Files, Jobs, Materials (AMS).
- Settings: top and bottom; Edit printer dialog (with keyboard); New group and Export backup dialogs.
- Add printer screen; Files loading skeleton.

## Measured frame behaviour

| Scenario | Frames | Janky | p50 | p90 | p99 |
|---|---|---|---|---|---|
| Fleet scroll (9 swipes) | 674 | 5.49% | 9 ms | 10 ms | 27 ms |
| Detail scroll (8 swipes) | 621 | 2.58% | 8 ms | 10 ms | 16 ms |
| Idle fleet, 12 s | 4 | — | 53 ms | 53 ms | 53 ms |
| Tab switch (Controls→Files) | ~22 | 30–55% | 10–17 ms | 22–32 ms | 150–250 ms |

Idle churn is low (four frames in twelve seconds). Scrolling is smooth at the 120 Hz threshold. **Tab switching still has a one-frame 150–250 ms spike in the debug build**; it is consistent across targets and does not improve on repeat, so it is not network loading. This is the main unresolved jank item.

## Fixed in this pass

1. **Tabs moved to the top, one line, 12 sp.** Previously the shared camera and current-job block pushed the tab row to ~1100 px; “Overview” and “Materials” wrapped to two lines and the Materials tab was effectively invisible without scrolling. Tabs now sit directly under the app bar and each tab owns its scroll area.
2. **Files list is a real `LazyColumn`.** It previously rendered up to 50 full cards inside the page’s single scroll column. It now composes only visible rows, with a four-card skeleton while loading and a thin progress bar on refresh.
3. **File cards simplified.** Removed the redundant “Preview” button and “Tap for preview” hint; the row tap still opens previews, leaving Start and the overflow menu. “Save” renamed “Download”.
4. **Home add button moved to the top bar.** The extended FAB covered the last card and floated over mid-list content. Bottom content padding reduced accordingly; the plus icon is now beside Settings.
5. **Card size option.** Edit printer now offers Compact (no camera panel) or With camera. This is persisted in `PrinterProfile.cardSize` and is useful for printers without a camera.
6. **Queue/timelapse polish.** Empty queues hide Start/Pause and explain where queued files come from; reorder uses icon buttons; timelapse and history filenames truncate to one line instead of wrapping.
7. **Backup/security (previous pass).** Auto-backup and device-transfer are disabled with explicit extraction rules.

## Second pass (same day)

- **Camera freeze — root cause fixed.** `SnapshotLoader` had an in-memory `LruCache` keyed only by URL and width, with no TTL. Every 8 s `NetworkImage` re-requested the same key and got the original bitmap back, so fleet camera tiles never changed. Live camera loads now bypass the cache (`useCache = false`) and refresh every 1.5 s while printing, 8 s when idle. Verified with two home-screen captures 5 s apart: the Voron camera crop changed from a zero diff to a clear frame-to-frame diff. File thumbnails keep the cache.
- **Settings printer rows** now use a single overflow menu (Move up / Move down / Remove), removing the dense row of arrows and delete icon.
- **Version** is now `0.3.0` (`versionCode 3`); the About card reads the real `BuildConfig.VERSION_NAME` instead of a hardcoded string.
- **Controls:** E-stop has a red outline and error colour; idle temperature controls say “Off” instead of “target 0°”; the bed-mesh empty state has a working Refresh button.
- **Fleet empty state:** “Nothing in offline” replaced with “No offline printers”, “No printers printing”, “No printers idle”, etc.
- **Dynamic colour** is hidden below Android 12, where it has no effect.
- **Bed mesh rendering** moved from one flat rectangle per probe (visible grid banding on a 28 × 30 SV08 mesh) to a bilinear-interpolated bitmap. The renderer now preserves the physical mesh aspect ratio (the SV08 213 × 213 mm area is square, not a wide rectangle), is centred at up to 260 dp tall, and shows the mesh dimensions, probe count and height spread. Blue → neutral → red with a zero marker on the legend. Verified against the SV08 `default` profile.

## Remaining issues

- **Tab-switch first frame.** 150–250 ms p99 in debug. A minified debug build was measured and made no difference, so it is not R8/resource shrinking. Same-tab taps are smooth (p99 18–27 ms), so this is first composition of the target tab. Next step is either a pager that preloads adjacent tabs or a release (non-debuggable) profile. Do not call the UI completely jank-free until this is re-measured.
- **Low-contrast helper text** in some empty states and disabled buttons; check against Material 3 contrast ratios.
- **Tablet/large-screen pass not run**; this audit is phone-only.
- **Long timelapse names truncate**, so filenames with a common prefix are hard to distinguish. A detail sheet on tap would help.

## Verdict

The visible structural problems are fixed: tabs no longer wrap or bury content, the file list is virtualised, loading has a skeleton, and the fleet view no longer has a floating button covering cards. Scrolling and idle behaviour are good. Tab switching still needs a release-build profile before claiming a completely jank-free UI.
