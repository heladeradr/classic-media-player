# Third-party notices

This project's own code is MIT licensed (see `LICENSE`). Parts of it are ported from the
Android Open Source Project (AOSP, `android13-qpr3-release`) and remain under the
**Apache License 2.0** (https://www.apache.org/licenses/LICENSE-2.0), Copyright (C) The Android Open Source Project:

| File (under `app/src/com/heladeradragon/hdsclassicmediaplayer/`) | Derived from (AOSP) |
| --- | --- |
| `a13/Cam.java`, `a13/CamUtils.java`, `a13/Frame.java`, `a13/HctSolver.java` | `core/java/com/android/internal/graphics/cam/*` (original licence headers kept) |
| `a13/A13Palette.java` | `packages/SystemUI/monet` (`ColorScheme.kt`, `Shades.java`), Android 13 wallpaper-colour palette |
| `NoiseShader.java` | `packages/SystemUI/.../TurbulenceNoiseShader.kt` (AGSL), Android 13 media turbulence noise |

`libs/api-82.jar` is the Xposed API (compile-time only); see `libs/NOTICE.md`.
