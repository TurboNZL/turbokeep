# TurboKeep, native

The rewrite onto one Rust core and the engine's two painters (Compose on Android, egui on desktop and in the browser). Nothing here is released yet; the released apps are `apps/`.

1. **Rules** (`core`, done): what `apps/android/.../core` does, with its tests.
2. **State and requests** (done for the notes themselves): `app` is what `ui/Store.kt` does (connecting, lists, search, changes with undo, own order, adding, the open note), with `save`, `whole` and `api`. Not yet in: what the settings pages and tag editing ask of the server (password, tokens, all tags, server update, import, export, emoji pictures); those come with their pages.
3. **Pages** (`core/src/screens.rs`, names and layouts in `pages.rs`): connect, Home, Archive, Bin, the open note, Settings, and the sheets for tags and due dates, described with the engine's `screens` module (`screens/`, a copy; `scripts/screens-gate.mjs` checks it). The painters come next: `jni` and a Compose app with `turbonzl.kit.paint`.
4. Desktop and browser with `egui-paint`.

## Not in the shared parts yet
The released app has these and `screens` has no way to say them; they are asked of the session that owns the kit, never added here:
- a Markdown note editor (the open note is a plain text field for now);
- swiping a row to archive or bin it;
- dragging rows into your own order (the core does it, `shift` and `drop_note`; nothing can call them);
- a date picker (a due date is typed, or one of three);
- a tag column beside the list on wide windows.

## Not described yet
Editing tags, account and device settings, server update, import and export, emoji pictures, and undo on the message line (the core has it, the screen does not say it yet).
