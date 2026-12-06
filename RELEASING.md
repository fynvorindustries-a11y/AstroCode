# How updates reach players

**You push code to `main` in AstroCode. That's it.**

1. The "Release" workflow runs on every push that changes `src/`, `build.gradle`, `settings.gradle` or `VERSION_BASE`.
2. It picks the next version itself (`VERSION_BASE` + run number, e.g. 5.1.7), builds the app, hashes every built file
   against the previous release, packs only what changed, signs the manifest and publishes it to AstroLauncher > Releases.
   The run's summary page lists exactly which files changed.
3. Installed launchers check at launch and every 30 minutes. When they see the new release they download ONLY the changed
   files (HTTP range requests), verify the signature and every hash, and replace just those files.
   - At launch: the launcher restarts into the new version by itself, a few seconds after opening.
   - While open: it downloads in the background and shows "Restart now", so a running game is never interrupted.
   - If the new version fails to start, the old one is restored automatically.

Docs-only or workflow-only commits do not publish a release.

## What players download
Each release has `ASTRO-Setup-<version>.exe`: a branded Inno Setup installer (`installer/ASTRO.iss`, wizard art in `installer/*.bmp`; no admin rights needed). It installs into
`%LOCALAPPDATA%\ASTRO`, adds a Start menu entry and a desktop shortcut, and appears in Settings > Apps so it can be
uninstalled. After that one install, the app keeps itself up to date. `ASTRO-<version>-win.zip` is the same app
without an installer (portable).

## Safety checks the release runs before publishing
- The built `ASTRO.exe` is started for 12 seconds. If it exits at once, the release stops (nothing broken is published).
- The manifest signature is checked against `trusted-keys.json`. If `UPDATE_SIGNING_KEY` is the wrong key, the release stops.

## Changing the first two numbers
Edit `VERSION_BASE` (e.g. `5.1` -> `6.0`) and push. The last number is the workflow run count and always goes up.

## Players can turn auto-install off
`autoInstallUpdates` in settings.json (default true). When off, they see "Update now" and click it.

## One-time secrets (AstroCode > Settings > Secrets and variables > Actions)
- `UPDATE_SIGNING_KEY`: private Ed25519 key (base64 PKCS#8); the public half is `k1` in `src/main/resources/updater/trusted-keys.json`.
- `RELEASE_TOKEN`: token with Contents read & write on AstroLauncher.
