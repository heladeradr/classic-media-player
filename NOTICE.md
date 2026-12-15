# Third-party notices

This project is licensed under the **Apache License 2.0** (see `LICENSE`). Parts of it are ported from the
Android Open Source Project (AOSP, `android13-qpr3-release`), Copyright (C) The Android Open Source Project:

| File (under `app/src/com/heladeradragon/hdsclassicmediaplayer/`) | Derived from (AOSP) |
| --- | --- |
| `a13/Cam.java`, `a13/CamUtils.java`, `a13/Frame.java`, `a13/HctSolver.java` | `core/java/com/android/internal/graphics/cam/*` (original licence headers kept) |
| `a13/A13Palette.java` | `packages/SystemUI/monet` (`ColorScheme.kt`, `Shades.java`), Android 13 wallpaper-colour palette |
| `app/res/drawable/preview_play_button.xml`, `preview_pause_button.xml` | `packages/SystemUI/res/drawable/ic_media_play_button.xml`, `ic_media_pause_button.xml` (the play/pause animated vectors, unchanged; AOSP `android17-qpr2-release`) |
| `NoiseShader.java` | `packages/SystemUI/.../TurbulenceNoiseShader.kt` (AGSL), Android 13 media turbulence noise |

`libs/api-82.jar` is the Xposed API (compile-time only); see `libs/NOTICE.md`.


The icons in `app/res/drawable/preview_*.xml` are Material Symbols (Outlined) by Google, Apache License 2.0: https://github.com/google/material-design-icons
