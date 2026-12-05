# BrainPal Lite, Phase 1

Native Android (Kotlin) app that detects and counts individual Instagram Reels using an AccessibilityService. Phase 1 only: no limits, interventions, blocking, other apps, statistics UI or social features.

## Install (debug APK)
1. Copy `app-debug.apk` to the phone, open it, allow "install unknown apps" for the source.
2. Open **BrainPal Lite**, tap **Enable accessibility service**, pick *BrainPal Lite Reel counter*, accept. On Android 13+ you may need App info > three dots > "Allow restricted settings" first.
3. Open Instagram > Reels. The main screen shows the count, time in Reels and the last detection result.

## Build
JDK 17, Android SDK 35 (`ANDROID_HOME`), Gradle 8.9: `gradle testDebugUnitTest assembleDebug lintDebug`. APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Node dump mode (needed before detection can be trusted)
The Instagram resource IDs and layout were NOT inspected on a real install (no device access). To fix that:
1. In the app pick the screen label (reels-player, home-feed, profile, comments-open, direct-messages, explore, stories), switch **Dump mode** on.
2. Open that Instagram screen for ~5 seconds, repeat for each label.
3. Switch Dump mode off, tap **Share node dump**, send the text back. Each snapshot has the Instagram version, Android version and device, plus per node: class, resource id, visibility, bounds, text, description.
Dumps contain on-screen text (captions, names, DMs if you open them). Delete with **Clear node dump**; skip the DM screen if you do not want to share it.

## Detection design
- `core/InstagramRules.kt`: the only Instagram-specific file. Reels viewer = visible node `com.instagram.android:id/clips_viewer_view_pager` (from AntiDoom, UNVERIFIED here). Comment/share sheet = visible `layout_comment_thread_edittext` or `bottom_sheet_container` (also unverified). Identity = creator (`Reel by X` or `@handle`) + caption prefix (40 chars, digits stripped), only nodes whose centre is on screen. Components are SHA-256 hashed (6 bytes) before storage.
- `core/ReelCounter.kt`: events are triggers only. A reel counts once after 750 ms on screen; last 40 reels of the day are remembered (survives restart); comments/share sheet freeze state; leaving the viewer needs two non-reel reads; day rolls at device-local midnight.
- Pure Kotlin core, unit-tested on the JVM with synthetic node trees.

## Permissions
`BIND_ACCESSIBILITY_SERVICE` (flags: report view IDs). v0.3.0 no longer filters events by package, because the block/check-in overlay must disappear when you leave Instagram; the service reads screen content ONLY when the foreground package is `com.instagram.android` and ignores every other app's events apart from noting the package name. Overlays use TYPE_ACCESSIBILITY_OVERLAY (no extra permission). No internet permission, no storage permission (dump file is in app-specific external storage). Not a disability aid; it uses accessibility only to read Instagram's on-screen text locally.

## Licenses
GPL-3.0-or-later. Detection approach and some label lists are adapted from AntiDoom (GPL-3.0), see NOTICE.

## Phase 3 (v0.3.0): limits, check-ins, breaks, blocking
Settings on the main screen (0 = off): daily limit, warn when N left, check-in every N reels, hard block at limit until midnight, snooze minutes, break minutes, countdown seconds. Check-in screen: breathing circle, countdown, Stop (home screen), Continue, Snooze, Take break. At the limit: same screen titled "Daily limit reached", repeats every 10 further reels unless snoozed; with hard block the Reels feed is covered by a block screen until local midnight (snooze never lifts it). Breaks block the Reels feed for the set time. Only the Reels viewer is covered; messages/profile/home still work. Pure logic in `core/Policy.kt` (unit-tested). Preview buttons show the screens without scrolling.

## v0.5.0
Statistics screen (daily/weekly/monthly, Instagram minutes via Usage Access), study hours that block only the Reels viewer, and a no-secret commitment lock (fixed end, 24h cooldown early unlock, optional device-admin uninstall friction). Calls, DMs and other apps are never touched.
