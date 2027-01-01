# TurboKeep, native

The rewrite onto one Rust core and the engine's two painters (Compose on Android, egui on desktop and in the browser). Nothing here is released yet; the released apps are `apps/`.

1. **Rules** (`core`, done): what `apps/android/.../core` does, with its tests.
2. State and requests: saving (`save`), kept notes (`whole`) and the API (`api`) are in; what `ui/Store.kt` holds (what is open, the lists, undo) comes next.
3. Pages described with the engine's `screens` module; the phone paints them with `turbonzl.kit.paint`.
4. Desktop and browser with `egui-paint`.

Missing in the shared parts (asked of the session that owns them when step 3 reaches them): a Markdown note editor, and a tag column beside the list on wide windows.
