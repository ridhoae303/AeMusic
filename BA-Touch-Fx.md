# BA Touch FX

**Blue Archive-inspired touch effects for Android.**

A custom touch overlay with its own palette, tap patterns, trails, and particle effects.

![Android Framework](https://img.shields.io/badge/Android-Framework-3DDC84?logo=android&logoColor=white)
![Java 8](https://img.shields.io/badge/Java-8-orange?logo=openjdk&logoColor=white)
![Java and Smali](https://img.shields.io/badge/Integration-Java%20%7C%20Smali-blue)
[![BA Touch FX License](https://img.shields.io/badge/License-BA%20Touch%20FX%20License-lightgrey)](BA-TOUCH-FX-LICENSE)

## Overview

BA Touch FX is an Android touch overlay inspired by Blue Archive's on-screen touch effect (`FX_Touch`-style). It follows the same general interaction idea: taps trigger an impact effect, finger movement leaves a trail, and multiple fingers can be tracked at once. The colors and visual effects in this project are custom.

The overlay observes touch input while allowing normal Android view dispatch to continue. Existing buttons, click listeners, and app UI are not meant to be replaced by this effect layer.

This repository includes the Java source, a full Smali implementation, and matching Java/Smali lifecycle examples. It is a **source drop-in**, not a complete Android Studio or Gradle project.

## Preview

<table>
  <tr>
    <td width="50%" align="center">
      <strong>Touch effect</strong><br />
      <video src="https://github.com/user-attachments/assets/ec8e3bba-1160-419e-b6a1-2b42f23acf9c" controls muted playsinline preload="metadata" width="100%">
        <a href="https://github.com/user-attachments/assets/ec8e3bba-1160-419e-b6a1-2b42f23acf9c">Open touch effect preview</a>
      </video>
    </td>
    <td width="50%" align="center">
      <strong>Finger movement</strong><br />
      <video src="https://github.com/user-attachments/assets/0a2b01da-f884-4df1-a82e-9f56d98e03d4" controls muted playsinline preload="metadata" width="100%">
        <a href="https://github.com/user-attachments/assets/0a2b01da-f884-4df1-a82e-9f56d98e03d4">Open finger movement preview</a>
      </video>
    </td>
  </tr>
</table>

## Features

| Feature | Details |
| --- | --- |
| **Color palette** | 25 custom RGB colors with smooth transitions. |
| **Touch trails** | Each active finger gets its own trail, which fades shortly after release. |
| **Multi-touch** | Tracks up to 32 Android pointer IDs. |
| **Tap patterns** | Five impact styles: classic pulse, twin ripple, prism sweep, orbit halo, and triple echo. The same style is not played twice in a row. |
| **Particles** | Bubble, soft-smoke, glow, and spectral-dust effects. |
| **Rendering** | OpenGL ES 3.0 first, OpenGL ES 2.0 fallback, then Canvas if the GL renderer cannot start. |
| **Lifecycle handling** | Per-`Activity` guards prevent duplicate overlays and unnecessary renderer work. |

## Compatibility

- Java 8 compatible.
- No lambda expressions, method references, or Stream API.
- Uses Android framework classes; no third-party Java libraries are bundled.
- No Gradle wrapper, manifest, or build configuration is included. Use the build setup already present in your Android project.
- OpenGL rendering is skipped below Android API 8. The Canvas fallback and legacy single-touch input path are used instead.

## Activity lifecycle

| `Activity` method | Call placement | Purpose |
| --- | --- | --- |
| `onCreate()` | Immediately after `setContentView(...)` | Installs the touch overlay. |
| `onPause()` | Before `super.onPause()` | Pauses the effect layer while the Activity is in the background. |
| `onResume()` | After `super.onResume()` | Resumes the effect layer. |
| `onDestroy()` | Before `super.onDestroy()` | Removes the overlay and restores the original content view where possible. This is final cleanup. |

The guard is per `Activity`, not global. Separate `Activity` instances can each have their own overlay, and repeated calls for the same instance are handled safely.

**Important:** `removeTouchEffectsInOnDestroy()` is terminal for that `Activity` instance. Do not use it as a temporary pause; after removal, that instance is not meant to install the overlay again.

## Rendering notes

- The renderer tries OpenGL ES 3.0 first, then OpenGL ES 2.0. If EGL setup or rendering fails, it falls back to Canvas.
- The GL renderer allocates a direct vertex buffer of `102,400 × 6 × 4` bytes (about **2.34 MiB**). That is the vertex buffer alone, not the app's total graphics memory use.
- Effect state uses fixed pools: 32 touch tracks, 96 trail points per track, 32 tap-ring slots, and 160 particle slots. Up to 24 bubbles can be active at once.
- Frames are requested while effects are active. The renderer stops requesting animation frames once everything is idle.

These are implementation details, not an FPS or battery-life guarantee. Actual performance depends on the device, Android version, and graphics driver.

## License

This project uses the **BA Touch FX License**, a custom license written for this repository. Read [`LICENSE`](BA-TOUCH-FX-LICENSE) before using, modifying, or redistributing the code.

## Disclaimer

BA Touch FX is an unofficial, fan-made project inspired by Blue Archive's on-screen touch effect (`FX_Touch`-style). The implementation, color palette, and visual variations are custom, and this repository does not include official game assets. Blue Archive and its related names and trademarks belong to their respective owners. This project is not affiliated with, endorsed by, or connected to the official game or its publisher.

## Credits

Created by **ridhoae303** — <https://github.com/ridhoae303>
