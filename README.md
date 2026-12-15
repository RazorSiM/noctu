# Noctu

A distraction-free, OLED-first Android EPUB reader built in pure Kotlin and Jetpack Compose, featuring a native `StaticLayout` pagination engine (zero WebView), OPDS 1.2/2.0 catalog browsing, and KOReader `kosync` progress synchronization.

## Screenshots

<table>
  <tr>
    <td align="center">
      <img src="docs/screenshots/library.png" alt="Noctu Library screen" width="260"/><br/>
      <sub><b>Library</b> · Covers, progress &amp; sync status</sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/reader.png" alt="Noctu clean OLED Reader" width="260"/><br/>
      <sub><b>OLED Reader</b> · Native StaticLayout &amp; Status Line</sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/reader-hud.png" alt="Noctu Reader HUD" width="260"/><br/>
      <sub><b>Reader HUD</b> · Scrubber, TOC, Sync &amp; Search</sub>
    </td>
  </tr>
  <tr>
    <td align="center">
      <img src="docs/screenshots/reader-layout.png" alt="Noctu Layout bottom sheet" width="260"/><br/>
      <sub><b>Layout Sheet</b> · 5 themes, variable fonts &amp; spacing</sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/catalogs.png" alt="Noctu OPDS Catalogs screen" width="260"/><br/>
      <sub><b>OPDS Catalogs</b> · 1.2 &amp; 2.0 browse, search &amp; download</sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/settings.png" alt="Noctu Settings screen" width="260"/><br/>
      <sub><b>Settings</b> · kosync, Linked Folder &amp; controls</sub>
    </td>
  </tr>
</table>

## Features

- **Native EPUB 2 & 3 Renderer (No WebView)**: Parses XHTML into structured blocks and paginates directly with Android `StaticLayout` for fast page turns, low RAM usage, and exact character offsets.
- **OLED-First Ergonomics**: True `#000000` ground (`OLED Warm`, `OLED Pure`, `Charcoal`, `Sepia`, `Daylight`), full-screen immersive reading (hides both status and navigation gesture bars), minute-boundary `ACTION_TIME_TICK` status line, left-edge Extra-Dim brightness drag, configurable Tap Zones, and volume-key page turns.
- **Typography & Layout**: Bundled variable fonts (`Literata`, `Source Serif 4`, `DM Sans`) plus custom `.ttf`/`.otf` import, adjustable font size/weight, line spacing, margins, justification, and publisher indents.
- **Library & Linked Folders**: Import EPUBs into managed storage or link an external Storage Access Framework (SAF) folder (e.g., Syncthing) while preserving reading history and bookmarks across unavailability or file moves.
- **OPDS 1.2 & 2.0 Catalogs**: Browse, paginate, and search (including OpenSearch) Calibre, Kavita, Komga, or self-hosted OPDS feeds with origin-scoped credentials stored in Android Keystore and deduplicated `.part` downloads. Cleartext HTTP is permitted alongside HTTPS for self-hosted LAN/VPN servers.
- **KOReader `kosync` Progress Sync**: Partial-MD5 and filename document hashing, best-effort XPointer + percentage mapping, offline `WorkManager` retry queue, and pre-upload conflict reconciliation.

## Scope & Non-Goals

Noctu is intentionally focused on **reflowable EPUB** reading. Fixed-layout EPUBs, PDF/CBZ/MOBI, continuous vertical scrolling, highlights/notes, TTS, reading heatmaps, DRM, and Lua plugins are out of scope.

## Requirements & Installation

- **Android**: Android 11 (API 30) or newer.
- **Download**: Grab the latest `.apk` (and verify against `SHA256SUMS.txt`) from [GitHub Releases](https://github.com/RazorSiM/noctu/releases).

## Building from Source

### With `devenv` (Nix)

```bash
devenv shell -- ./gradlew testDebugUnitTest lintDebug assembleDebug
```

### With standard Android SDK & JDK 21

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

To build minified release artifacts locally:

```bash
./gradlew assembleRelease bundleRelease
```

## CI & Release Process

- **CI** (`.github/workflows/ci.yml`): Runs `testDebugUnitTest`, `lintDebug`, and `assembleDebug` on every push and pull request to `main`.
- **Automated SemVer Releases** (`.github/workflows/release.yml`): Uses [`release-please`](release-please-config.json) with [Conventional Commits](https://www.conventionalcommits.org/):
  - `fix:` bumps **patch** (`0.1.0` → `0.1.1`)
  - `feat:` bumps **minor** (`0.1.0` → `0.2.0`)
  - `feat!:` / `BREAKING CHANGE:` bumps **major** (`0.1.0` → `1.0.0`)
  - Merging the generated release PR updates `version.txt` + `CHANGELOG.md`, tags `vX.Y.Z`, builds `noctu-vX.Y.Z.apk`, `noctu-vX.Y.Z.aab` (Android App Bundle), and `SHA256SUMS.txt`, and uploads them to the GitHub Release.
- **Release Signing Secrets** (optional, in GitHub **Settings → Secrets and variables → Actions**):
  - `ANDROID_KEYSTORE_BASE64`: Base64-encoded `.jks`/`.keystore` file
  - `ANDROID_KEYSTORE_PASSWORD`
  - `ANDROID_KEY_ALIAS`
  - `ANDROID_KEY_PASSWORD`

  If these secrets are not set, the release workflow still runs and attaches `-unsigned.apk` and `-unsigned.aab` artifacts.
- **Google Play Deployment** (`.github/workflows/deploy-play.yml`): Manual workflow (**Actions → Deploy to Google Play → Run workflow**) that builds and uploads the signed `.aab` + R8 `mapping.txt` to Google Play.
  - Defaults to the latest GitHub Release tag, `alpha` track, and `completed` status (all selectable at dispatch time).
  - Requires `PLAY_SERVICE_ACCOUNT_JSON` (Google Play service account JSON key) plus the release signing secrets above.

## License

- Noctu source code is licensed under the [MIT License](LICENSE).
- Bundled typefaces (`Literata`, `Source Serif 4`, and `DM Sans`) are licensed under the [SIL Open Font License 1.1](https://openfontlicense.org/).
