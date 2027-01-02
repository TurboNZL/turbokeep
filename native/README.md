# TurboKeep, native

The rewrite onto one Rust core and the engine's two painters (Compose on Android, egui on desktop and in the browser). Nothing here is released yet; the released apps are `apps/`.

1. **Rules** (`core`, done): what `apps/android/.../core` does, with its tests.
2. **State and requests** (done for the notes themselves): `app` is what `ui/Store.kt` does (connecting, lists, search, changes with undo, own order, adding, the open note), with `save`, `whole` and `api`. Not yet in: what the settings pages and tag editing ask of the server (password, tokens, all tags, server update, import, export, emoji pictures); those come with their pages.
3. Pages described with the engine's `screens` module; the phone paints them with `turbonzl.kit.paint`.
4. Desktop and browser with `egui-paint`.

Missing in the shared parts (asked of the session that owns them when step 3 reaches them): a Markdown note editor, and a tag column beside the list on wide windows.
