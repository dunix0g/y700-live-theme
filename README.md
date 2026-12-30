# Y700 Live Theme & Transition Engine

Multi-style, JSON-driven native Android `WallpaperService` (Kotlin + OpenGL ES 3.0 + GLSL `#version 300 es`) with a shared WebGL2 transition studio, designed for high-resolution tablets (`3040×1904` landscape / `1904×3040` portrait).

## Highlights

- **Single-Source Shaders**: All scene and transition shaders in `shaders/` target `#version 300 es` and run identically in both the WebGL2 interactive preview studio and the Android OpenGL ES 3.0 engine.
- **5 Built-in Theme Styles + Slot 6+ Extensibility**:
  1. `gallery` — Hand-painted illustration gallery with tunable color grading and procedural gouache fallback.
  2. `telemetry` — Matte engineering instrument panel (`1px` vernier rulers, `00°` polar radar reticle, `OSC // PHI` waveform, `VU // dB` meter).
  3. `riso` — Japanese Risograph editorial print (`15°/45°/75°` halftone spot-ink plates on tactile paper stock).
  4. `tactical` — Cold gunmetal modular grid with single-point tactical amber highlight.
  5. `pixel` — Original procedural rooftop pixel diorama rendered at exact `380×238` (landscape) / `238×380` (portrait) with `GL_NEAREST` ×8 integer scaling and Bayer 4×4 ordered-dither sky palettes.
  6. `slot6+` — Drop a new directory containing `pack.json` (plus optional images and `shaders/*.frag`) into `packs/` or the app's external packs folder without recompiling the APK.
- **Causal Visual Transitions**:
  - `osc_line` — A sweeping sine beam cuts the daytime artwork into night mode and damps directly into the resident `OSC // PHI` waveform.
  - `riso_register` — Separates the frame into 3 misregistered halftone plates, swaps inks per drum, then snaps into crisp alignment.
  - `radar_sweep` — Polar sweep arm extracts Sobel edge contours of the outgoing artwork into phosphor trails before settling on the instrument grid.
  - `pixel_collapse` (and `:reverse`) — Quantizes continuous artwork through integer grid divisors and Bayer 4×4 dithering into sharp `380×238` pixels.
  - `shadow_hour` — Optional `00:00` emerald-jade palette shockwave for the pixel rooftop.
  - `light_ripple` — Anisotropic wave anchored to each illustration's annotated light source (`focus: [fx, fy]`): color temperature shifts ahead of directional brushstroke reveal.
- **Plugged / Unplugged Dual Power Policy**: Uses `BatteryManager.EXTRA_PLUGGED != 0` (compatible with hardware charge-limit / bypass charging) for 60 fps plugged ambient motion and strict 0 fps static idle on battery.

## Local Preview & Loopback Bridge

```bash
./bin/y700-live-bridge start
# Open http://127.0.0.1:47700/preview/
```

The loopback bridge binds strictly to `127.0.0.1:47700`. Private user illustrations stay in `packs-private/` (gitignored) and are served only locally over loopback.

## License

MIT — see [LICENSE](LICENSE). Standard mathematical references (Bayer 1973 ordered dither matrix, classic halftone screen angles) are documented in shader headers.
