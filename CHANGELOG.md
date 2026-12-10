# Changelog

## [0.4.0](https://github.com/tader/pocket-office-launcher/compare/v0.3.0...v0.4.0) (2026-12-10)


### Features

* **suite:** command-bar context agent popup ([b7d8424](https://github.com/tader/pocket-office-launcher/commit/b7d842471ec48c086d07de5e8f07338b2d6f38e4))
* **suite:** command-bar context agent popup ([e775c62](https://github.com/tader/pocket-office-launcher/commit/e775c62e0f530eced2797ab71b8003e8a13c5c3b))

## 0.3.0 (2026-12-07)

- Move human Chat into the separate Pocket Office Chat app; Core now hosts the Agent and its context popup.
- Connect a compatible Chat app through an explicit, revocable setup consent and a narrow signature-protected broker.
- Keep Office and GitHub credentials in Core and on the server; Chat starts with a fresh local store.
- List standalone Chat in the App Store.

## 0.2.4 (2026-12-07)

- Restore compact Chat chrome with viewport-aware unread and latest carets.
- Keep App Store metadata available offline with shared server caching and bounded retries.
- Preserve existing assets during automated release uploads.

## 0.2.3 (2026-12-07)

- Find conversations with search-first navigation, unread filters and Next unread.
- Switch chats consistently with keyboard and touch while retaining drafts and reading position.
- Navigate to First unread and Jump to latest, with unread dividers and clear history recovery states.
- Keep conversation controls usable in compact layouts and while composing with the software keyboard.

## 0.2.2 (2026-12-05)

- Move Chat unread-count aggregation off the UI thread, retaining snapshots while counts refresh.
- Preserve ordinary read transitions across metadata refreshes.
- Verify original dataset ownership during legacy Chat upgrades while retaining history, drafts, queued messages and unread state.
- Fence sync against server reconfiguration and gate unread counts after detected dataset restores.

## 0.2.1 (2026-12-05)

- Recover when Android evicts a verified cached APK and reconcile restored downloads with installed apps.
- Interrupt cancelled network transfers and immediately allow another download.
- Pin the experimental publisher certificate for first installs and updates.
- Match release URLs to the selected tag and filename.
- Add clear-search feedback for empty results and identify standalone FreeCell.

## 0.2.0 (2026-12-05)

- Add an App store in System for stable Pocket Office and FreeCell GitHub releases.
- Verify download SHA-256, package, Android/CPU compatibility and signing continuity before Android installation.
- Preserve verified downloads while granting installation permission or reopening the store.
- Integrate FreeCell with numbered deals, undo, hints and keyboard controls.
- Preserve existing UI translations when regenerating the localization catalog.
