#version 300 es
precision highp float;
precision highp int;

in vec2 vUv;
out vec4 fragColor;

uniform vec2  uResolution;   // Exact logical pixel grid: 380x238 (landscape) or 238x380 (portrait)
uniform float uTime;
uniform float uPlugged;
uniform vec2  uFocus;        // Celestial body position (GL coords)
uniform vec3  uPalette[16];  // 16-color indexed palette
uniform vec4  uSceneExtra;   // x: mode (0 dawn,1 day,2 dusk,3 night,4 shadow), y: starAmount, z: litWindows, w: shadowFlag

#include "lib/bayer.glsl"

// Deterministic integer hash for crisp pixel stars & lit windows
int ihash(int n) {
  n = (n << 13) ^ n;
  return (n * (n * n * 15731 + 789221) + 1376312589) & 0x7fffffff;
}

float fhash2(ivec2 p) {
  return float(ihash(p.x * 374761393 + p.y * 668265263)) / 2147483647.0;
}

// Flat-bottomed retro anime pixel cloud cluster test (integer pixel coords)
int sampleCloud(ivec2 p, int baseY, int spanX, int seed) {
  int bx = p.x / spanX;
  int lx = p.x - bx * spanX;
  float r1 = fhash2(ivec2(bx, seed));
  if (r1 < 0.36) return 0; // Sky gap between cloud clusters

  int cx = int(float(spanX) * (0.28 + 0.44 * fhash2(ivec2(bx, seed + 7))));
  int rx = int(float(spanX) * (0.22 + 0.16 * r1));
  int h  = int(10.0 + 16.0 * fhash2(ivec2(bx, seed + 19)));

  // Three overlapping puffs forming a crisp anime cumulus silhouette
  int dx0 = lx - cx;
  int dy0 = p.y - baseY;
  bool inMain = (dy0 >= 0) && (dx0 * dx0 * 100 / max(rx * rx, 1) + dy0 * dy0 * 100 / max(h * h, 1) <= 100);

  int dx1 = lx - (cx - rx * 6 / 10);
  int rx1 = max(rx * 6 / 10, 4);
  int h1  = max(h * 65 / 100, 4);
  bool inL = (dy0 >= 0) && (dx1 * dx1 * 100 / max(rx1 * rx1, 1) + dy0 * dy0 * 100 / max(h1 * h1, 1) <= 100);

  int dx2 = lx - (cx + rx * 6 / 10);
  int rx2 = max(rx * 55 / 100, 4);
  int h2  = max(h * 58 / 100, 4);
  bool inR = (dy0 >= 0) && (dx2 * dx2 * 100 / max(rx2 * rx2, 1) + dy0 * dy0 * 100 / max(h2 * h2, 1) <= 100);

  if (!(inMain || inL || inR)) return 0;

  // Lit top crown vs shaded underside with Bayer 4x4 dither transition
  float shadeT = float(dy0) / max(float(h), 1.0);
  float dither = bayer4x4(p);
  return (shadeT > 0.34 + 0.22 * (dither - 0.5)) ? 2 : 1;
}

void main() {
  ivec2 res = ivec2(max(uResolution, vec2(1.0)));
  ivec2 px = clamp(ivec2(floor(vUv * vec2(res))), ivec2(0), res - 1);
  float t = uTime * uPlugged;
  int mode = int(floor(uSceneExtra.x + 0.5));
  float starAmt = uSceneExtra.y;
  float winAmt = uSceneExtra.z;

  // Palette index selected strictly as integer 0..15 (zero anti-aliased blending!)
  int colIdx = 0;

  // 1. Bayer 4x4 ordered-dithered 4-band sky gradient (y = 0 bottom .. res.y-1 top)
  float skyH = clamp(float(px.y - 54) / max(float(res.y - 54), 1.0), 0.0, 1.0);
  float bandF = (1.0 - skyH) * 3.0; // 0 at top zenith -> 3 at horizon
  int b0 = clamp(int(floor(bandF)), 0, 2);
  float bFrac = fract(bandF);
  colIdx = (bFrac > bayer4x4(px)) ? (b0 + 1) : b0;

  // 2. Discrete pixel stars in upper sky (dusk / night / shadow)
  if (starAmt > 0.05 && px.y > 108) {
    float sr = fhash2(px);
    if (sr > 1.0 - 0.0042 * starAmt) {
      int blink = (ihash(px.x * 19 + px.y * 37 + int(floor(t * 2.0))) & 7);
      colIdx = (blink == 0) ? 5 : 14;
    }
  }

  // 3. Celestial body (Sun / Moon / Dark Hour Full Moon) centered at uFocus
  ivec2 cel = ivec2(floor(uFocus * vec2(res)));
  ivec2 dCel = px - cel;
  int r2 = dCel.x * dCel.x + dCel.y * dCel.y;
  int celR = (mode == 4) ? 18 : 13;
  // Subtle Bayer dither halo around moon/sun
  int haloR = celR + 10;
  if (r2 <= haloR * haloR && r2 > celR * celR) {
    float hf = 1.0 - (sqrt(float(r2)) - float(celR)) / float(haloR - celR);
    if (hf * 0.55 > bayer4x4(px)) {
      colIdx = (mode == 4) ? 5 : 3;
    }
  }
  if (r2 <= celR * celR) {
    if (mode == 3) {
      // Crisp pixel crescent moon at night
      ivec2 cut = dCel - ivec2(-5, 3);
      if (cut.x * cut.x + cut.y * cut.y > (celR - 2) * (celR - 2)) {
        colIdx = 14;
      }
    } else {
      colIdx = 14;
    }
  }

  // 4. Three parallax bands of integer-stepping pixel clouds
  int driftFar  = int(floor(t * 1.5));
  int driftMid  = int(floor(t * 3.0));
  int cFar = sampleCloud(ivec2(px.x + driftFar + 400, px.y), 146, 92, 11);
  if (cFar == 1) colIdx = 4;
  else if (cFar == 2) colIdx = 5;

  int cMid = sampleCloud(ivec2(px.x + driftMid + 900, px.y), 114, 118, 29);
  if (cMid == 1) colIdx = 4;
  else if (cMid == 2) colIdx = 5;

  // 5. Distant layered city skyline (far & near silhouettes + blinking tower + lit windows)
  int colFarW = 14;
  int farB = px.x / colFarW;
  int farH = 68 + int(28.0 * fhash2(ivec2(farB, 101)));
  if (px.y <= farH) {
    colIdx = 6;
  }

  // Radio transmission tower silhouette on right horizon
  int towerX = res.x * 84 / 100;
  if (px.y >= 64 && px.y <= 136) {
    int halfW = max(1, (136 - px.y) / 14);
    if (abs(px.x - towerX) <= halfW && ((px.y % 4 == 0) || abs(px.x - towerX) == halfW || px.y > 122)) {
      colIdx = 7;
    }
    if (abs(px.x - towerX) <= 1 && abs(px.y - 137) <= 1) {
      int beacon = int(floor(t * 1.6)) & 1;
      if (beacon == 0 || uPlugged < 0.5) colIdx = 15;
    }
  }

  int colNearW = 18;
  int nearB = (px.x + 7) / colNearW;
  int nearH = 56 + int(32.0 * fhash2(ivec2(nearB, 211)));
  if (px.y <= nearH) {
    colIdx = 7;
    // Lit 1x2 apartment windows at dusk / night / shadow
    if (winAmt > 0.1 && px.y > 50 && px.y < nearH - 3) {
      int wx = (px.x + 7) % colNearW;
      int wy = px.y % 5;
      if (wx >= 3 && wx <= colNearW - 4 && (wx % 3 == 0) && wy <= 1) {
        float litR = fhash2(ivec2(nearB * 7 + wx, px.y / 5));
        if (litR > 0.62) colIdx = 14;
      }
    }
  }

  // 6. Rooftop chain-link safety fence (y: 44 .. 110) — razor-sharp 1px diamond mesh
  int parapetTop = 44;
  int fenceTop = 108;
  if (px.y > parapetTop && px.y <= fenceTop) {
    // Diagonal 1px chain-link mesh
    if (((px.x + px.y) % 6 == 0) || ((px.x - px.y + 800) % 6 == 0)) {
      if ((px.x + px.y) % 12 == 0) {
        colIdx = 11; // Metallic glint
      } else {
        colIdx = 8;  // Wire shadow
      }
    }
    // Middle tension cable & top rail
    if (px.y == 76 || px.y == fenceTop || px.y == fenceTop - 1) {
      colIdx = (px.y == fenceTop) ? 11 : 9;
    }
    // Vertical fence posts every 54 logical pixels
    int postMod = (px.x + 12) % 54;
    if (postMod == 0 || postMod == 1) {
      colIdx = (postMod == 0) ? 10 : 8;
    }
  }

  // 7. Rooftop pinwheel / anemometer atop fence post (4 discrete integer sprite frames!)
  int pinX = 258;
  int pinY = fenceTop + 12;
  if (px.x == pinX && px.y >= fenceTop && px.y <= pinY) {
    colIdx = 10; // Stem
  }
  ivec2 dp = px - ivec2(pinX, pinY);
  if (abs(dp.x) <= 7 && abs(dp.y) <= 7) {
    int pFrame = int(floor(t * 5.0)) & 3;
    bool blade = false;
    bool tip = false;
    if (pFrame == 0 || pFrame == 2) {
      blade = (abs(dp.x) <= 6 && dp.y == 0) || (abs(dp.y) <= 6 && dp.x == 0);
      tip = (dp.x == 6 && dp.y == 1) || (dp.x == -6 && dp.y == -1) || (dp.y == 6 && dp.x == -1) || (dp.y == -6 && dp.x == 1);
      if (pFrame == 2) tip = (dp.x == 6 && dp.y == -1) || (dp.x == -6 && dp.y == 1) || (dp.y == 6 && dp.x == 1) || (dp.y == -6 && dp.x == -1);
    } else {
      blade = (abs(dp.x) == abs(dp.y)) && (abs(dp.x) <= 5);
      tip = (abs(dp.x - dp.y) == 1) && (abs(dp.x) >= 3) && (abs(dp.x) <= 5);
    }
    if (blade || tip) colIdx = 15;
    if (abs(dp.x) <= 1 && abs(dp.y) <= 1) colIdx = 14;
  }

  // 8. Left rooftop stairwell penthouse & elevated steel-truss water tank
  int houseR = 88;
  int houseTop = 122;
  if (px.x >= 14 && px.x <= houseR && px.y >= parapetTop && px.y <= houseTop) {
    // Roof overhang coping
    if (px.y >= houseTop - 3) {
      colIdx = (px.y == houseTop) ? 11 : 10;
    } else if (px.x >= houseR - 14) {
      // Shaded right side wall
      colIdx = 8;
    } else {
      colIdx = 9;
      // Steel stairwell door & louver vents
      if (px.x >= 30 && px.x <= 52 && px.y >= parapetTop && px.y <= parapetTop + 44) {
        colIdx = (px.x == 30 || px.x == 52 || px.y == parapetTop + 44) ? 8 : 7;
        if (px.x >= 34 && px.x <= 48 && px.y >= parapetTop + 28 && px.y <= parapetTop + 38 && (px.y % 2 == 0)) {
          colIdx = 10;
        }
        if (px.x == 49 && px.y == parapetTop + 20) colIdx = 14; // Door handle glint
      }
      // Wall highlight bevel
      if (px.x == 14 || px.x == 15) colIdx = 10;
    }
  }

  // Water tank on truss legs atop penthouse (y: 123..164)
  if (px.x >= 26 && px.x <= 72 && px.y > houseTop && px.y <= 164) {
    if (px.y <= 136) {
      // Steel support legs + X-brace
      bool leg = (px.x == 32 || px.x == 33 || px.x == 65 || px.x == 66);
      bool brace = (abs((px.x - 32) - (px.y - houseTop) * 2) <= 1) || (abs((66 - px.x) - (px.y - houseTop) * 2) <= 1);
      if (leg || brace) colIdx = 8;
    } else {
      // Cylindrical water tank body with pixel highlight strip
      int tankTop = 161;
      if (px.y <= tankTop) {
        colIdx = (px.x < 36) ? 10 : ((px.x > 58) ? 8 : 9);
        if (px.y == 146 || px.y == 154) colIdx = 8; // Steel hoops
        if (px.y == tankTop && px.x >= 30 && px.x <= 68) colIdx = 11;
      } else if (px.x >= 44 && px.x <= 54) {
        colIdx = 10; // Top hatch lid
      }
    }
  }

  // 9. Wooden rooftop bench & swaying potted plants (y: 44..64)
  // Bench (x: 118..172)
  if (px.x >= 118 && px.x <= 172 && px.y >= parapetTop && px.y <= parapetTop + 14) {
    bool leg = (px.x == 122 || px.x == 123 || px.x == 167 || px.x == 168);
    bool seat = (px.y == parapetTop + 8 || px.y == parapetTop + 9);
    bool back = (px.y == parapetTop + 13 || px.y == parapetTop + 14);
    if (seat || back) colIdx = (px.y == parapetTop + 14 || px.y == parapetTop + 9) ? 10 : 8;
    else if (leg) colIdx = 8;
  }

  // Terracotta planter box & 2-frame swaying foliage (x: 204..242)
  int sway = (int(floor(t * 1.8)) & 1);
  if (px.x >= 206 && px.x <= 240 && px.y >= parapetTop && px.y <= parapetTop + 9) {
    colIdx = (px.y == parapetTop + 9) ? 15 : 8;
  }
  if (px.x >= 202 && px.x <= 244 && px.y > parapetTop + 9 && px.y <= parapetTop + 26) {
    int lx = px.x - 223 - sway * ((px.y > parapetTop + 18) ? 1 : 0);
    int ly = px.y - (parapetTop + 10);
    if (lx * lx * 10 + ly * ly * 28 <= 2800) {
      int leafN = ihash(lx * 13 + ly * 29) & 3;
      colIdx = (ly > 7 && leafN != 0) ? 13 : 12;
      // Tiny pixel blossoms
      if ((lx == -7 && ly == 11) || (lx == 5 && ly == 12) || (lx == 11 && ly == 8)) {
        colIdx = 15;
      }
    }
  }

  // 10. Foreground concrete parapet wall & rooftop deck floor (y: 0..44)
  if (px.y <= parapetTop) {
    if (px.y >= parapetTop - 3) {
      colIdx = (px.y == parapetTop) ? 11 : 10; // Sun-lit concrete coping slab
    } else if (px.y == parapetTop - 4) {
      colIdx = 8; // Cast lip shadow
    } else if (px.y >= 16) {
      // Parapet concrete wall with vertical expansion joints & subtle Bayer weathering
      colIdx = 9;
      if (px.x % 46 == 0) colIdx = 8;
      if (px.x % 46 == 1) colIdx = 10;
      if (px.y < 23 && float(23 - px.y) / 8.0 > bayer4x4(px)) colIdx = 8;
    } else {
      // Lower rooftop floor shadow apron
      colIdx = (px.y == 15) ? 8 : ((px.y % 8 == 0 && px.x % 24 == 0) ? 9 : 8);
    }
  }

  fragColor = vec4(uPalette[clamp(colIdx, 0, 15)], 1.0);
}
