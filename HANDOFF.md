# My Watch — Handoff

Branch: `r-00-5313` · Repo: ELRFAAY/My-watch- (fork of Gadgetbridge, AGPL-3.0)
Owner talks in Egyptian Arabic, short, phone-friendly. Keep replies the same.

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
