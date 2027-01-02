# TurboKeep, native

The rewrite onto one Rust core and the engine's two painters (Compose on Android, egui on desktop and in the browser). Nothing here is released yet; the released apps are `apps/`.

1. **Rules** (`core`, done): what `apps/android/.../core` does, with its tests.
2. **State and requests** (done for the notes themselves): `app` is what `ui/Store.kt` does (connecting, lists, search, changes with undo, own order, adding, the open note), with `save`, `whole` and `api`. Not yet in: what the settings pages and tag editing ask of the server (password, tokens, all tags, server update, import, export, emoji pictures); those come with their pages.
3. **Pages** (`core/src/screens.rs`, names and layouts in `pages.rs`): connect, Home, Archive, Bin, the open note, Settings, and the sheets for tags and due dates, described with the engine's `screens` module (`screens/`, a copy; `scripts/screens-gate.mjs` checks it). The phone draws them with the kit's painter (`jni/`, `android/`): a try-out app with its own id, beside the released one. The workflow "Native app" builds it and uses it on an emulator. Not in it yet: widgets, voice, sharing into the app, its own updater.
4. Desktop and browser with `egui-paint`.

## Shared parts this needed
The Markdown page, swiping a row, dragging rows, a month to pick a date in and the tag column on wide windows were added to the engine's `screens` for this (2027-01-02). None has been tried on a phone.

## Not described yet
Editing tags, account and device settings, server update, import and export, emoji pictures, and undo on the message line (the core has it, the screen does not say it yet).
