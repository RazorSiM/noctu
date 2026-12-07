# Privacy Policy for Noctu

**Effective date:** December 7, 2026  
**Application ID:** `wtf.raz.noctu`  
**Source repository:** <https://github.com/RazorSiM/noctu>

## Overview

Noctu is an offline-first, open-source EPUB reader for Android. Your reading activity belongs to you. Noctu does **not** collect, store, transmit, sell, or share any personal data, analytics, telemetry, crash reports, or advertising identifiers.

## Data Collection & Developer Servers

- Noctu operates **no developer-controlled servers, accounts, or analytics backends**.
- No usage tracking, crash reporting SDKs, or advertising SDKs are included in the app.

## On-Device Storage

All library and reading data stays exclusively on your device:

- Imported EPUB files, custom fonts, library metadata, reading progress, bookmarks, and preferences are stored in app-private storage (`Room` database, `DataStore`, and internal files).
- Optional credentials for user-configured OPDS catalogs or KOReader `kosync` servers are encrypted on-device using AES-256-GCM keys backed by Android Keystore.
- Android system cloud backup (`android:allowBackup`) is disabled.

## User-Initiated Network Connections

Noctu only makes network requests when you explicitly configure and use optional network features:

- **OPDS Catalogs:** Browsing, searching, and downloading EPUBs from OPDS 1.2/2.0 servers you add.
- **KOReader Sync (`kosync`):** Syncing reading progress with a `kosync` server you configure.

These requests are sent directly to the server addresses you provide. Those self-hosted or third-party servers are governed by their own privacy policies and practices.

## Permissions

- **`INTERNET` & `ACCESS_NETWORK_STATE`:** Used solely for optional, user-configured OPDS catalog browsing/downloads and `kosync` progress synchronization.
- **Storage Access Framework (SAF):** Used when you choose to import an EPUB, import a custom `.ttf`/`.otf` font, or link an external EPUB folder. Noctu only accesses files and folders you explicitly select.

## Children's Privacy

Noctu does not knowingly collect any personal information from anyone, including children under 13.

## Contact

If you have questions about this Privacy Policy, please open an issue at <https://github.com/RazorSiM/noctu/issues>.
