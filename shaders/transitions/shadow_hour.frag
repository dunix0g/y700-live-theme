#version 300 es
precision highp float;
precision highp int;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uFrom;
uniform sampler2D uTo;
uniform float uProgress;
uniform float uTime;
uniform vec2  uResolution;
uniform vec2  uFocusTo;
uniform vec2  uLogicalSize;
uniform vec3  uAccentTo;
uniform vec3  uInkTo;

#include "lib/common.glsl"
#include "lib/bayer.glsl"
#include "lib/noise.glsl"

// Sample strictly at integer logical pixel centers so 380x238 blocks stay 100% razor-sharp
vec3 sampleCell(sampler2D tex, ivec2 cell, ivec2 iGrid) {
  ivec2 c = clamp(cell, ivec2(0), iGrid - 1);
  return texture(tex, (vec2(c) + 0.5) / vec2(iGrid)).rgb;
}

void main() {
  if (uProgress <= 0.0001) {
    fragColor = texture(uFrom, vUv);
    return;
  }
  if (uProgress >= 0.9999) {
    fragColor = texture(uTo, vUv);
    return;
  }

  float p = clamp(uProgress, 0.0, 1.0);
  vec2 grid = max(uLogicalSize, vec2(1.0));
  ivec2 iGrid = ivec2(grid);
  ivec2 cell = clamp(ivec2(floor(vUv * grid)), ivec2(0), iGrid - 1);
  float b = bayer4x4(cell);

  // Moon anchor in logical pixel space (380x238 has square logical pixels on 16:10 Y700)
  vec2 moonPx = floor(uFocusTo * grid) + 0.5;
  vec2 dPx = (vec2(cell) + 0.5) - moonPx;
  float distPx = length(dPx);
  float ang = atan(dPx.y, dPx.x);

  // Shockwave radius expands from moon out past bottom-left corner (~345 logical px)
  float waveT = pow(max(clamp(p / 0.93, 0.0, 1.0), 1e-5), 1.45);
  float waveR = mix(-6.0, 415.0, waveT);

  // Quantized electric jitter along the shockwave perimeter (strictly evaluated per logical cell)
  float timeStep = floor(p * 24.0);
  float ringJitter = (valueNoise(vec2(ang * 6.0, timeStep * 0.45)) - 0.5) * 8.0
                   + (valueNoise(vec2(ang * 15.0 + 3.1, timeStep * 0.85)) - 0.5) * 3.0;
  float signedD = distPx - (waveR + ringJitter);

  // Inside the ring: Bayer 4x4 cell-by-cell ordered palette flip into Dark Hour uTo
  float flipZone = clamp(-signedD / 36.0, 0.0, 1.0);
  float useTo = step(b, flipZone);

  vec3 fromCol = sampleCell(uFrom, cell, iGrid);
  vec3 toCol   = sampleCell(uTo, cell, iGrid);
  vec3 col     = mix(fromCol, toCol, useTo);

  // Turquoise chromatic dispersion ring on integer logical pixel offsets (zero blurry filtering)
  float waveActive = step(0.005, p) * (1.0 - step(0.96, p));
  if (waveActive > 0.5 && signedD > -14.0 && signedD < 7.0) {
    vec2 radDir = (distPx > 0.5) ? (dPx / distPx) : vec2(1.0, 0.0);
    ivec2 shiftPx = ivec2(round(radDir * 2.0));

    // Chromatic channel split strictly on integer logical pixels
    vec3 cNeg = (useTo > 0.5) ? sampleCell(uTo, cell - shiftPx, iGrid) : sampleCell(uFrom, cell - shiftPx, iGrid);
    vec3 cPos = (useTo > 0.5) ? sampleCell(uTo, cell + shiftPx, iGrid) : sampleCell(uFrom, cell + shiftPx, iGrid);
    vec3 dispersed = vec3(cNeg.r, col.g, cPos.b);

    // Dark Hour turquoise shockwave band (#5CE6C8 & #4AA894) with Bayer dithered edge
    vec3 turqBright = vec3(0.3608, 0.9020, 0.7843); // #5CE6C8
    vec3 turqDeep   = vec3(0.2902, 0.6588, 0.5804); // #4AA894
    float ringBand = 1.0 - abs(signedD + 3.0) / 9.5;
    float inRingDither = step(b, clamp(ringBand * 0.85, 0.0, 1.0));
    vec3 ringCol = mix(dispersed, mix(turqDeep, turqBright, step(0.45, ringBand)), inRingDither * 0.78);
    col = mix(col, ringCol, step(-12.5, signedD) * step(signedD, 5.5));

    // Fluorescent yellow-green #C7F578 pixel electric arcs crackling along the shockwave crest
    vec3 arcVolt = vec3(0.7804, 0.9608, 0.4706); // Exact #C7F578
    float arcNoise = valueNoise(vec2(ang * 18.0 + timeStep * 0.6, distPx * 0.16));
    float fineSpark = hash12(vec2(cell) + timeStep * 13.7);

    float onCrest = step(-2.2, signedD) * step(signedD, 1.6);
    float onArcZone = step(-5.5, signedD) * step(signedD, 3.8);
    float isMainArc = onCrest * step(0.34, arcNoise);
    float isBranchArc = onArcZone * step(0.68, arcNoise) * step(0.48, fineSpark);
    float isTurqSpark = onArcZone * step(0.54, arcNoise) * step(0.72, fineSpark);

    if (isTurqSpark > 0.5) {
      col = turqBright;
    }
    if (isMainArc > 0.5 || isBranchArc > 0.5) {
      col = arcVolt;
    }
  }

  fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
