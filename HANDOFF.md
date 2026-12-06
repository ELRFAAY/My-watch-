# My Watch — Handoff

Branch: `r-00-5313` · Repo: ELRFAAY/My-watch- (fork of Gadgetbridge, AGPL-3.0)
Owner talks in Egyptian Arabic, short, phone-friendly. Keep replies the same.

## WORKING RULES (owner, 2026-12-06) — read first
- NOTHING stays local. Every finished step is committed and pushed to `r-00-5313` right away, and this file is updated in the SAME commit (what is done, what is left). Any other account/session must be able to continue from this file alone.
- After each step: tell the owner the commit hash + one line, then start the next step.
- Doc-only commits: add `[skip ci]` to the message (a CI build takes ~14 min). Code/UI commits: no `[skip ci]`, the owner downloads the APK from the run (artifact `my-watch-fast-apk`).
- No Android SDK here: XML/Kotlin is only verified by CI. Check the run result before calling a step done; if it fails, fix first. A failed run with "Could not resolve ... maven" is a network blip: `gh run rerun <id>`.
- Commit messages end with the attribution lines given by the session reminder.

## STEPS (status updated 2026-12-06)
Reference look = owner's screen recordings of the old Da Fit app, in the repo root: `VID-20261130-WA0139.mp4` (steps/sleep/workout) and `VID-20261130-WA0140.mp4` (weight, water, discover, profile). Seen in them: each section has its OWN color: steps = turquoise (~#1DE0C8), sleep = purple (~#9B7BF7), workout records = orange/yellow (~#FFBE3D), weight = green (~#20D0A0), water = blue (~#4C6EF5). Each section screen: colored header with title + close, day/week/month tabs, big chart area, then white explanation cards. "Today" screen: big title "اليوم", white rounded cards, a colored rounded icon tile on the side of each card, bottom nav with 4 icons.
- [x] S1. Section colors — DONE 2026-12-06 (CI result: check the run of the S1 commit). `ActivityChartsActivity`: `applySectionColor()` tints the tab bar (new id `charts_tab_bar`) + selected-tab pill per chart tab; single-chart mode shows a solid color strip. Colors in `colors.xml` (`section_steps/sleep/workout/weight/water`). Mapping: activity+stepsweek=turquoise, sleep=purple, activitylist/cycling/speedzones/livestats/altitude/calories=orange, weight=green, hydration=blue, others keep the theme green. Chart colors inside fragments: DONE via color resources (steps_color=#1DE0C8, hydration_color=#4C6EF5, sleep stages = purple shades deep #6B4FE0 / light #9B7BF7 / REM #C9B8FB). Workout/weight charts not recolored.
- [x] S2. "Today"-style cards — DONE 2026-12-06 (check CI run of the S2 commit). (a) New style `Widget.App.CardView` (28dp corners, parent M3 Elevated) set as `materialCardViewStyle` in the 4 base themes in `values/styles.xml` => every dashboard/overview card is now big and rounded; device cards (`device_itemv2.xml`, 32dp) set their own style. (b) `dashboard_widget_header.xml`: the `tile_icon` is now a 28dp green rounded tile (`drawable/tile_icon_bg.xml`, tint `tab_pill`, icon `tab_pill_on`), label margin 10dp. (c) DONE: per-widget tile colors — `renderHeader` in `TileRenderers.kt` maps the widget icon to a section color (`sectionColorForIcon`: steps/distance turquoise, sleep purple, timer/calories orange, weight green, drink blue) and tints the badge; other widgets keep theme default. Chart bar colors: see S1 line; bottom nav of 4 icons NOT done (app uses its own navigation).
- [ ] S3. In-app watch-face catalogue (download + install from inside the app). BLOCKED on owner: needs the real JSON of `list` (see "Watch face upload: current state")
- [ ] S4. Calls: answer from the watch (see "Calls" below). IN PROGRESS 2026-12-06: owner says REJECT works but pressing ANSWER just makes the call screen disappear on the watch. Diagnostic added in `MoyoungDeviceSupport` (unknown op from CMD_NOTIFY_PHONE_OPERATION -> log + English toast "Watch phone operation: N"). NEXT: owner installs the build, gets a call, presses answer on the watch and tells us the number in the toast (or sends the log). Number shown -> add it as ARG_OPERATION_ANSWER_INCOMING_CALL and map to `GBDeviceEventCallControl.Event.ACCEPT`, then remove the toast. No toast -> it is classic Bluetooth (HFP): owner must pair the watch's second Bluetooth device for calls; nothing to fix in the BLE code.

## Calls: answering from the watch (owner report, 2026-12-06)
- Watch has a mic and can make calls, but when a call comes in, pressing answer on the watch does nothing (screen just closes).
- Code facts: the Moyoung BLE protocol here only has watch->phone `CMD_NOTIFY_PHONE_OPERATION` (103) with ops 0 play/pause, 1 prev, 2 next, 3 REJECT call, volume. There is NO "answer" op in `MoyoungConstants`. Handler: `MoyoungDeviceSupport` around line 445.
- Hypothesis (unverified): answering with the watch mic runs over classic Bluetooth (HFP, separate pairing as a headset), not BLE. Owner should check phone Bluetooth settings for a second device with the watch's name and pair it for calls/audio. Ask the owner if answering worked with Da Fit.
- If it is BLE after all: capture an HCI snoop log while answering with Da Fit, find the op byte, add it next to ARG_OPERATION_DROP_INCOMING_CALL and map to `GBDeviceEventCallControl.Event.ACCEPT`.

## Watch face upload: current state (2026-11-29/12-06)
- 2026-12-06 (owner: "the watch refuses / does not pull the face"): compared our code with dawfu: packet framing (fe ea 20 09 74 + size, fee2 / fee6) is IDENTICAL. Differences fixed in the commit after 9e13f7b: (1) writes on fee2/fee6 are now WRITE_NO_RESPONSE like dawfu (before: characteristic default); (2) `ff ff hi lo` AFTER the last chunk is the normal completion frame (JieLi CRC16, poly 0x1021 init 0xFEEA) and is now treated as success; before the data it is still a refusal; (3) local CRC16 is logged and shown in the refusal text. If it STILL refuses at chunk 0 with `ff ff 00 00`: the watch rejects before any data = size/free space/model, not framing. Next test: the small file (56,804 bytes), watch disconnected from Da Fit/phone BT settings, then HCI snoop from Da Fit.
- Upload code works up to the first packet; the watch REFUSES with `ff ff 00 00` at chunk 0/635 (file `d98cb2766af9bbb8f5a1d1839be94fdd.bin`, 154,941 bytes). Commit 4645c40 reports this clearly. Owner has a second, smaller file `bf21d278423517690b018b1402aecc8b.bin` (56,804 bytes); result of trying it NOT received yet. Source of the files: unknown (owner does not remember).
- If the small file is refused too: the problem is the first message we send (format/order), not the file. Then ask the owner for an HCI snoop log of an upload with Da Fit and compare.
- Catalogue: `https://api-cdn.moyoung.com/faces/v3/list?tpls=38&fv=MOY-9542-2.0.8` answers `{"code":-4,"message":"Tag is required"}` (needs a `tag` param). Owner got 404 for one of the other guessed URLs (not sure which). The sandbox here cannot reach that server: owner must paste the JSON of a working URL. dafit-canvas (src/lib/moyoung.ts) shows the real params.
- Settings search in English was discussed and CANCELLED by the owner (do not do it).

## Done
- App icon + README icon
- Moyoung Smart Watch Hammer (MOY-9542) device support
- Arabic translation: batches 1–2 (~3264 of ~6616 strings in `values-ar/strings.xml`)
- CI (`.github/workflows/android-fast.yml`): builds `assembleMainlineFast` (optimized `fast` build type, debug-signed). Artifact: `my-watch-fast-apk`
- Decision (CHANGED 2026-11-29): owner got "conflicts with an existing package" on install. Cause: `fast` used the upstream applicationId + the upstream Pebble provider authority (`com.getpebble.android.provider`), and was signed with a debug key that CI regenerates on every run. Fix: `fast` build type now has `applicationIdSuffix = ".mywatch"` (package `nodomain.freeyourgadget.gadgetbridge.mywatch`), its own authority via `app/src/fast/res/values/strings.xml`, and a fixed keystore `app/my-watch-fast.keystore` (committed on purpose, force-added; pass `mywatch123`, alias `mywatch`; personal build only, never Play). First install of this build is clean (new package id); later builds update over it.

## Requested next (from owner, dictated)
1. Revamp the app's **main screen** (UI).
2. Add **watch faces** (he said "سيمات" — CONFIRMED = watch faces, not app themes).
   - Wants MANY themes.
   - Idea: take them from a free site that offers lots of themes, IF allowed.
   - **First verify** the source's license/terms before copying anything.
3. Record everything he says here in this file.

## Notes for the watch faces task
- Owner's watch: Smart Watch Hammer, ROUND (photo, 2026-11-29). Pixel size unknown: do not guess; read it from the watch (step 1 done: CMD_QUERY_SUPPORT_WATCH_FACE is sent on connect and the raw reply is shown in device details; waiting for the owner to send it). He means support for all screen shapes (round, square, rectangle).
- Face source found: MoYoung's own catalogue, queried by watch type (tpls) and firmware (fv): api.moyoung.com/v2/faces, api-cdn.moyoung.com/faces/v3/*. Used by e-labInnovations/dafit-canvas (see src/lib/moyoung.ts). Unofficial use; no terms found allowing third-party apps. Do not bulk copy or re-host; owner has not decided yet.
- Owner (2026-11-29): leave the build for now and focus on watch faces. Wants a face site (or similar) integrated into the app, with many faces, working on ALL watches: if he gets another watch, the same faces should work.
- Findings (2026-11-29): faces are specific to each watch's format/screen, so one file cannot work everywhere. For Moyoung (his Hammer watch) the app only switches built-in faces, no upload yet. Upload tools to study: david47k/dawfu (MIT), VicGuy/DaFup, david47k/dawft.

- Watch face support already exists per device in Gadgetbridge (e.g. `devicesettings_moyoung_watchface`, `supportsWatchfaceManagement` in the Moyoung coordinators). Check what the owner's watch supports before designing anything.
- Source check (not finished): big free galleries like AmazFaces (amazfitwatchfaces.com, 200k+ faces) are community-made works. No open license found for them, so do NOT bulk copy or re-host them. Safe options: (a) in-app button that opens the site/store and installs a face the user downloads, via the existing install flow; (b) bundle only faces with a clear open license (CC0/MIT/Apache/GPL-compatible) or our own.
- Repo is AGPL-3.0: anything bundled must be license-compatible. "Free to download" is not enough.
- Not yet decided: which watch the owner uses, which source, UI for browsing/installing faces.

## Watch faces: findings + status (2026-11-29, later)
- Owner's watch: Ben Hammer BSW-N1 (advertises as "Smart Watch Hammer"), 1.45" ROUND, firmware `MOY-9542-2.0.8`, MAC C9:52:DF:D6:30:9C. Pixel size NOT published; do not guess.
- CMD_QUERY_SUPPORT_WATCH_FACE (-124) returns an EMPTY payload on this watch: it cannot tell us the face type. The step-1 query is useless here (left in place, harmless).
- Catalogue: `https://api-cdn.moyoung.com/faces/v3/tag-list|list|face-detail`. `tpls` is REQUIRED (error `{"code":-2,"message":"tpls error"}` without it); `fv` = firmware string. `tpls=38` works. Owner confirmed the faces his Da Fit app shows for the watch are the same ones the catalogue returns for tpls=38 (#23916, #23878, #23804...). Web browser for the catalogue: dafit-canvas.elabins.com (tpls/fv typed by hand; defaults 38 / MOY-GKE5-2.2.7).
- face-detail returns `file` (a .bin URL) + size, no tpl/screen info. Sample (#23878, 116281 bytes): Type C, fileID 0x81, background object = 240x240. So tpls=38 faces are 240x240; whether the watch is really 240x240 is verified only by the upload test below. Other candidates if wrong: tpls 25 / 41 (360x360 per dawft README).
- Upload protocol (dawfu, MIT) is implemented: `MoyoungWatchFaceInstallHandler` (parses header, shown in the installer) + `MoyoungDeviceSupport.onInstallApp` (watch requests 244-byte chunks on fee3, app writes them to fee6; ack, then show slot 13). Constants in `MoyoungConstants` (CMD_UPLOAD_WATCH_FACE = 116). Needs negotiated MTU >= 247 (Hammer coordinator requests 508). NOT TESTED ON THE WATCH. To use: download a face .bin, then open/share it to the app and press install.
- CI for d5f6546 (watch face upload) was still running when the session ended: the owner is following it; compile NOT verified (no Android SDK here). If it fails, read the Actions annotations and fix `MoyoungDeviceSupport` / `MoyoungWatchFaceInstallHandler` first.
- Next: owner tests one face. If it shows correctly -> tpls=38/240x240 confirmed -> build the in-app catalogue screen (tpls=38, fv from the watch's FW; download only, no bulk copy), then the main-screen redesign (owner finds the current UI ugly/old: do it right after watch faces).

## Main-screen redesign: decisions (owner, 2026-11-29)
- Order: watch faces first (code written, untested), THEN the redesign. Owner finds the current UI "ugly and very old".
- Scope: main screen first (device list + device card: `ControlCenterv2`, `device_itemv2.xml`), the other screens in later steps.
- Method: refresh the existing XML/Material 3 theme (styles.xml already has GadgetbridgeTheme*/Dynamic* themes, Material 1.14). NO Compose rewrite (no Android SDK here, can't test before CI).
- Colors: must match the app logo (docs/app-icon.png): phosphor green. Sampled from the icon: green ~#68E850 / #50D068, dark background ~#182028 (icon background in resources: #202A2B), white accents #F8F8F8. Suggested: dark/AMOLED surfaces + one green accent, large rounded cards.
- DONE step 1 (2026-11-29, evening): CI for d5f6546 (watch-face upload) built OK. Palette switched to phosphor green: dark primary #68E850 (text on it #0B1F08 via `on_accent_green`), dark surfaces #182028 family, light primary #2A8C1D, subtab pills green-tinted. Device card (`device_itemv2.xml`): radius 32dp, bigger padding/icon. XML only, no Compose. Not yet seen on a device: owner to check the look, then next screens.
- Still pending from owner: test one watch-face upload on the watch, then the in-app faces catalogue screen (download only).

## Install problem (Play Protect)
- Owner sees "App blocked to protect your device" when installing the APK from a file manager. Cause (per Google's Play Protect docs): enhanced fraud protection blocks APKs sideloaded from browsers/messaging apps/file managers if the app declares SMS (RECEIVE_SMS/READ_SMS), notification-listener or accessibility permissions. Gadgetbridge declares SMS + notification listener. It is NOT about the debug signature (earlier guess was wrong), so a custom keystore won't fix it.
- Owner does not want to turn Play Protect off. Workaround: install via ADB (wireless debugging, e.g. LADB on the phone, or `adb install` from a PC). Dropping the permissions is not an option (notifications/SMS are core features).

## Arabic translation plan
- ~2395 translatable strings were still missing after batch 3. Split into 11 parts of ~215 strings, in file order of `values/strings.xml`.
- All 11 parts done. Last build was triggered at part 9; parts 10–11 and the plurals/lists pass are not built yet. Also left as-is: soundpeats_db_value, workout_value_rm, prefs_pebble_appstore_rebble, prefs_pebble_appstore_repebble. Also left as-is: qs_tile_label_*, soundpeats_eq_preset_acg, soundpeats_eq_preset_hifi, cardo_control_fm_frequency_subtitle. Also left as-is: healthconnect_settings, gymlink_title, antplus_title, media_source_usb, media_source_aux. Also left as-is: wifi_frequency_2_4_ghz, wifi_frequency_5_ghz, mp3. Owner wants NO CI builds until part 9: use "[skip ci]" in commit messages for parts 5–8, push part 9 without it to trigger the build. Also left as-is: sony_audio_hd, soundbrenner_pref_bpm_title. Also left as-is (brand/unit): jabra_equalizer_band_7600, watchface_widget_type_sp02, nothing_equalizer_dirac, sony_ambient_sound_noise_cancelling_short, redmi_buds_5_pro_equalizer_band_*k. Also left as-is: unit_bar_per_minute, unit_bar, unit_kcal_per_day, unit_rpm, unit_millimetre_of_mercury. Intentionally left in English (unit/brand names, show up in the "missing" list each time): device_rssi_dbm, heartrate_bpm_35, heartrate_bpm_55, unit_oxygen_toxicity_units, devicetype_solarflow, menuitem_zepp_flow, menuitem_bio_charge.
- Method: list names missing from `values-ar/strings.xml` (skip `translatable="false"` and pure-format strings), translate, append before `</resources>`. Check: names exist in English, no duplicates, same `%` placeholders, no raw `'` `"` `<` `&` in Arabic text (use « » for quotes), XML parses.
- Plurals and visible string-arrays (`values-ar/arrays.xml`) are translated too. Left in English on purpose: product/watch/model names, codec names, language names, date formats and stored value arrays.

## Open items
- Build an APK that includes translation parts 10–11 and plurals/lists
- Confirm CI build of the `fast` variant succeeds (not verified locally, no Android SDK here)
- Pushing needs a GitHub token with Contents (+ Workflows) write; revoke tokens pasted in chat
