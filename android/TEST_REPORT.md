# Test report, Phase 1 (2026-12-02)

## Actually run
- 16 JVM unit tests, all pass (`gradle testDebugUnitTest`): 20 distinct reels counts 20; quick flicks count 0; 30 repeated scans of one reel count 1; scroll back to seen reels does not recount; comment/share-sheet scrolling does not count or move the baseline; leaving to DMs and returning to the same reel does not recount; caption loading late is the same reel; counter survives a simulated process restart; resets at day change; feed time accrues only in Reels; labels-only screen gives NoKey; home feed/invisible pager are not reels; like-count changes do not change the fingerprint.
- Android lint (debug): 0 issues. APK builds, installs metadata check with aapt2 (minSdk 26, targetSdk 35, debug-signed).

## NOT done (be clear)
- **No physical-device or emulator test.** No Instagram install was available, so no real hierarchy was inspected.
- The unit tests use SYNTHETIC trees based on AntiDoom's documented layout. They prove the logic, not that Instagram's current UI matches. Resource IDs `clips_viewer_view_pager`, `layout_comment_thread_edittext`, `bottom_sheet_container` and the `Reel by X` description are unverified for the version on the user's phone.
- Brief scenarios 1-12 (20 real reels, scroll back, comments, DMs/profile, tabs, minimise, reboot, permission revoke, battery optimisation, non-reel screens) are all pending on-device. Reboot/revocation/battery handling is by design only (state persisted on each count; service re-binds automatically by Android when enabled).
- Not tested: Android 16 behaviour, other languages (English labels only), Instagram variants/clones.

## Known limitations
- If caption cannot be read, two reels from one creator can look identical.
- Reels opened from DMs or profiles may use a different container; unknown until dumped.
- Instagram changes IDs often; update only InstagramRules.kt.

# Phase 2 (v0.2.0), 2026-12-02
## Device evidence (reported by the user, not by me)
- Phase 1 build on his phone: detection fired ("counted"), count showed 12 in one run. One data point, NOT a full 20-reel verification. I did not witness it.
## Added
- Sessions (new after >2 min away from the Reels feed), per-session count and time; day roll archives yesterday into a 90-day daily history; last-50 counted log (hashes only); history of remembered reels per day raised 40 -> 100; time in comments/share sheet now counts as feed time.
- On-phone accuracy test: Start, scroll N reels, Stop, type how many you really watched; the app stores expected vs counted and totals false positives / false negatives.
## Run
- 25 JVM unit tests pass (16 Phase 1 + 9 new: session split/merge, session time = daily time, comments time, day archive, restart persistence of sessions/days, 60-reel scroll-back never recounts, log holds hashes only, accuracy maths). Lint: see below in README/lint run.
## Still not verified on a device
Session boundaries, day archive/midnight, accuracy dialog and new screen layout (not rendered here), reboot/permission-revoke behaviour, scenarios 3-12 of the brief.

# v0.2.1 fix round, 2026-12-02 (after the user's accuracy run)
- User run (reported, not witnessed): expected 11, counted 14 (3 false positives, 0 missed), 1m18s. Last detection showed "revisit". The user suspects the extra 3 were sponsored Reels.
- Cause is NOT proven. No node dump of that run exists. Candidates addressed: (1) sponsored reels were counted (the "Sponsored" label was only filtered out of the fingerprint, never used to skip); (2) a reel whose overlay text changes (burned-in captions, or a different text part winning as the caption) was not recognised as the same reel when scrolled back to, because history matching needed an identical/subset fingerprint.
- Fixes: ads detected by whole-text "Sponsored"/"Ad"/"Promoted" or a call-to-action label (Learn more, Shop now, Install now, ...) inside the on-screen reel page, never counted, noted once each ("Sponsored reels skipped today" on the main screen). "Paid partnership" creator posts are still counted. Reels that look like one already counted (same creator, or same text with no creator) now count only if their fingerprint stays unchanged for 3 s; genuine second reels from the same creator still count after 3 s steady. Counted log now shows each entry's dwell and an A flag for this case (hashes only).
- Tests: 32 JVM tests pass (7 new: ad not counted and noted once, CTA ad, paid partnership counted, reels around ads, caption churn not recounted, genuine same-creator reel counts after 3 s, relatedness rules). Lint 0 issues.
- UNVERIFIED: the ad markers are guesses from common Instagram labelling, not from a dump of his Instagram. If ads still count, a dump with label "sponsored-reel" (added to the dump spinner) is needed. Trade-off: a genuine reel from a creator already seen today that is watched under 3 s is not counted.

# v0.2.2, 2026-12-02
- First REAL Instagram evidence: a partial node dump pasted by the user (one normal Reel). Verified IDs: clips_viewer_view_pager, clips_media_info_component, clips_author_info_component, clips_author_username (text = handle), clips_caption_component (desc = caption), inline_follow_button. There is no "Reel by X" description on that reel, so the old creator detection was not firing. Creator and caption now come from the verified IDs, with the old heuristics as fallback.
- Ads: markers are searched everywhere on the reel page EXCEPT inside the caption; call-to-action labels count only in the lower half of the screen. The marker that fired is recorded and shown ("skipped because of: ..."), so a wrong skip is visible. The user's v0.2.1 run reported 7 ads skipped out of 18 reels; that is high and unaudited, and the dump had no ad sample. Ad markers remain UNVERIFIED against a real sponsored reel.
- 39 JVM tests pass (7 new on a tree shaped like the real dump). Lint 0 issues. No device run by me.

# v0.3.0 (Phase 3 + v0.2.2 fixes), 2026-12-02
- Included: v0.2.2 counting fixes (verified IDs, ad-marker audit display) plus Phase 3 limits, warning, check-ins with breathing + countdown, continue/stop/snooze, timed breaks, hard block until midnight, previews.
- Run: 47 JVM tests pass (8 new Policy tests: check-in cadence 20/40, warn at 45, limit at 50, repeat every 10, snooze suppresses soft prompts but not hard block, break expiry, day roll, all-off). Lint 0 issues.
- NOT verified on any device: overlay display and touch handling (TYPE_ACCESSIBILITY_OVERLAY), buttons, breathing animation, that GLOBAL_ACTION_BACK actually leaves the Reels viewer on his Instagram, that the overlay disappears when leaving Instagram, behaviour after reboot/permission revoke, battery. Audio of the reel may keep playing behind the overlay. Ad markers still unverified against a real sponsored reel.
- Design choices: removing the package filter is deliberate (see README); a block screen cannot be reliably dismissed by Back if Instagram's Reels is a bottom tab, so it offers Back and Home buttons.

## v0.5.0-lock (stats + study hours + commitment lock)
Verified: 60+ JVM unit tests pass (Stats, Lock, ClockGuard, Policy study gate); lint clean; APK builds.
NOT verified on a device: overlay, study-hour blocking, lock UI, device-admin flow, UsageStats permission flow, clock guard, ad markers.
Lock limits: no secret. Fixed end, 24h cooldown for early unlock. Can still be bypassed via phone Settings, safe mode, ADB, factory reset.

## v0.5.3
Fixes: opaque block screen, one Back out of Reels per block (10 s cooldown), 1 s guard re-scan while a block applies, rescan on window change, 1.5 s hide debounce (no flicker), "Test study block for 2 min" button. Unit tests added for break gate and debounce. NOT verified on device.

## v0.5.4
Escalation when a Reel stays on screen during a block: Back, then Home (2 s apart), then full-screen BlockActivity. NOT verified on device. Background activity launch may be blocked by the OS.
