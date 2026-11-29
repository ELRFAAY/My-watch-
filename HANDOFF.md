# My Watch — Handoff

Branch: `r-00-5313` · Repo: ELRFAAY/My-watch- (fork of Gadgetbridge, AGPL-3.0)
Owner talks in Egyptian Arabic, short, phone-friendly. Keep replies the same.

## Done
- App icon + README icon
- Moyoung Smart Watch Hammer (MOY-9542) device support
- Arabic translation: batches 1–2 (~3264 of ~6616 strings in `values-ar/strings.xml`)
- CI (`.github/workflows/android-fast.yml`): builds `assembleMainlineFast` (optimized `fast` build type, debug-signed). Artifact: `my-watch-fast-apk`
- Decision: keep the `fast` build as-is (no custom keystore, no package-name change)

## Requested next (from owner, dictated)
1. Revamp the app's **main screen** (UI).
2. Add **themes** (he said "سيمات" — assumed = app color themes; confirm if he means watch faces).
   - Wants MANY themes.
   - Idea: take them from a free site that offers lots of themes, IF allowed.
   - **First verify** the source's license/terms before copying anything.
3. Record everything he says here in this file.

## Notes for the themes task
- Existing theme setting: `pref_theme_*` in `app/src/main/res/xml/preferences.xml` and `values/arrays.xml` (system / light / dark / dynamic). `values/colors.xml`, `values/styles.xml` hold the palette.
- License: repo is AGPL-3.0, so any copied theme data must be license-compatible (CC0, MIT, Apache-2.0, GPL/AGPL-compatible). "Free to download" is not enough. Prefer generating palettes ourselves (seed colors → Material 3 palette) over copying a site's assets.
- Not yet decided: source of themes, how many, UI for picking them.

## Open items
- Arabic translation batch 3+
- Confirm CI build of the `fast` variant succeeds (not verified locally, no Android SDK here)
- Pushing needs a GitHub token with Contents (+ Workflows) write; revoke tokens pasted in chat
