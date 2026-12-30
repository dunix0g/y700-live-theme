#version 300 es
precision highp float;
precision highp int;

in vec2 vUv;
out vec4 fragColor;

uniform vec2  uResolution;
uniform float uTime;
uniform float uPlugged;
uniform vec2  uFocus;
uniform vec3  uColorBg;
uniform vec3  uColorInk;
uniform vec3  uColorAccent;
uniform vec3  uColorSub;
uniform vec4  uOscCfg;
uniform float uOscWidthPx;
uniform vec4  uGrade;
uniform float uVignette;

#include "lib/common.glsl"
#include "lib/noise.glsl"
#include "lib/grade.glsl"
#include "lib/osc.glsl"
#include "lib/polar.glsl"

void main() {
  vec2 uv = vUv;
  vec2 px = uv * uResolution;
  float aspect = uResolution.x / max(uResolution.y, 1.0);
  float pxY = 1.0 / max(uResolution.y, 1.0);
  float scale = uResolution.y / 952.0; // Normalized to 1520x952 reference, exact 2x at 3040x1904
  float isLight = step(0.5, luma(uColorBg));

  // 1. Matte anodized chassis background with subtle tactile micro-grain
  float microGrain = (hash12(floor(px)) - 0.5) * (isLight > 0.5 ? 0.018 : 0.022);
  vec2 gradD = (uv - vec2(0.5, 0.55)) * vec2(aspect, 1.0);
  vec3 col = uColorBg * (1.0 - 0.08 * dot(gradD, gradD)) + microGrain;

  // 2. Subtle coordinate crosshair grid
  float gridStep = 120.0 * scale;
  vec2 gCell = mod(px, gridStep) - 0.5 * gridStep;
  float crossH = step(abs(gCell.y), 0.55 * scale) * step(abs(gCell.x), 5.0 * scale);
  float crossV = step(abs(gCell.x), 0.55 * scale) * step(abs(gCell.y), 5.0 * scale);
  float crossMark = max(crossH, crossV);
  col = mix(col, uColorInk, crossMark * (isLight > 0.5 ? 0.14 : 0.12));

  // 3. Outer 1px instrument frame + 4-edge vernier ruler ticks (10 / 50 / 100 px scaled)
  float pad = 26.0 * scale;
  vec2 fromEdge = min(px, uResolution - px);
  float onFrameX = step(abs(fromEdge.x - pad), 0.65 * scale) * step(pad, px.y) * step(px.y, uResolution.y - pad);
  float onFrameY = step(abs(fromEdge.y - pad), 0.65 * scale) * step(pad, px.x) * step(px.x, uResolution.x - pad);
  col = mix(col, uColorInk, max(onFrameX, onFrameY) * 0.24);

  // Top & bottom vernier ticks
  float tickStep = 12.0 * scale;
  float tx = mod(px.x - pad, tickStep);
  float tIdxX = floor((px.x - pad) / tickStep);
  float isMajX = step(abs(mod(tIdxX, 10.0)), 0.1);
  float isMedX = step(abs(mod(tIdxX, 5.0)), 0.1);
  float tickLenX = mix(mix(4.5, 8.0, isMedX), 13.0, isMajX) * scale;
  float inTickX = step(tx, 1.0 * scale) * step(pad, px.x) * step(px.x, uResolution.x - pad);
  float topTicks = inTickX * step(pad, fromEdge.y) * step(fromEdge.y, pad + tickLenX);
  col = mix(col, uColorInk, topTicks * mix(0.22, 0.45, isMajX));

  // Left & right vernier ticks
  float ty = mod(px.y - pad, tickStep);
  float tIdxY = floor((px.y - pad) / tickStep);
  float isMajY = step(abs(mod(tIdxY, 10.0)), 0.1);
  float isMedY = step(abs(mod(tIdxY, 5.0)), 0.1);
  float tickLenY = mix(mix(4.5, 8.0, isMedY), 13.0, isMajY) * scale;
  float inTickY = step(ty, 1.0 * scale) * step(pad, px.y) * step(px.y, uResolution.y - pad);
  float sideTicks = inTickY * step(pad, fromEdge.x) * step(fromEdge.x, pad + tickLenY);
  col = mix(col, uColorInk, sideTicks * mix(0.22, 0.45, isMajY));

  // 4. Polar 00° radar reticle centered at uFocus
  vec2 pol = toPolarCW(uv, uFocus, aspect);
  float r = pol.x;
  float ang = pol.y; // 0..1 clockwise from 00° top
  float r1 = 0.095, r2 = 0.185, r3 = 0.275;

  float ring1 = aaLine(r - r1, 1.15 * scale, pxY);
  float ring2 = aaLine(r - r2, 1.15 * scale, pxY) * step(0.35, fract(ang * 48.0));
  float ring3 = aaLine(r - r3, 1.3 * scale, pxY);
  col = mix(col, uColorInk, max(ring1 * 0.30, max(ring2 * 0.32, ring3 * 0.42)));

  // Radar degree ticks around outer ring (every 15°, major every 90° including 00° top)
  float degStep = fract(ang * 24.0);
  float isDegLine = 1.0 - smoothstep(0.0, 0.055, min(degStep, 1.0 - degStep));
  float isCardinal = 1.0 - smoothstep(0.0, 0.015, min(fract(ang * 4.0), 1.0 - fract(ang * 4.0)));
  float tickBand = step(r3 - 0.008 - 0.010 * isCardinal, r) * step(r, r3 + 0.008 + 0.012 * isCardinal);
  col = mix(col, uColorInk, isDegLine * tickBand * mix(0.32, 0.62, isCardinal));

  // 00° North highlight notch on outer radar ring
  float northAngle = min(ang, 1.0 - ang);
  float northNotch = step(northAngle, 0.0035) * step(r3 - 0.006, r) * step(r, r3 + 0.028);
  col = mix(col, uColorAccent, northNotch * 0.92);

  // Subtle crosshairs inside radar
  vec2 dF = vec2((uv.x - uFocus.x) * aspect, uv.y - uFocus.y);
  float radCross = (aaLine(dF.x, 1.0 * scale, pxY) + aaLine(dF.y, 1.0 * scale, pxY)) * step(0.025, r) * step(r, r3);
  col = mix(col, uColorInk, clamp(radCross, 0.0, 1.0) * 0.14);

  // Subtle plugged radar sweep glint + passive blip
  float sweepAng = fract(uTime * 0.085 * uPlugged + 0.12);
  float trail = fract(sweepAng - ang);
  float wedge = exp(-trail * 11.0) * step(r, r3) * step(0.01, r);
  col = mix(col, uColorAccent, wedge * (isLight > 0.5 ? 0.10 : 0.14));
  float armLine = (1.0 - smoothstep(0.0, 0.0045, min(trail, 1.0 - trail))) * step(r, r3);
  col = mix(col, uColorAccent, armLine * 0.55);

  // Blip dot on middle orbit
  vec2 blipPos = uFocus + vec2(sin(1.12), cos(1.12)) * r2 / vec2(aspect, 1.0);
  float dBlip = length((uv - blipPos) * vec2(aspect, 1.0));
  float blipPulse = 0.65 + 0.35 * sin(uTime * 2.2 * uPlugged);
  col = mix(col, uColorAccent, (1.0 - smoothstep(0.003, 0.0065, dBlip)) * blipPulse);

  // 5. OSC // PHI baseline axis & resident sine waveform (shared lib/osc.glsl)
  float oscBaseLine = aaLine(uv.y - uOscCfg.x, 1.0 * scale, pxY) * step(0.04, uv.x) * step(uv.x, 0.96);
  col = mix(col, uColorInk, oscBaseLine * 0.16);
  float oscAxisTicks = step(abs(uv.y - uOscCfg.x), 0.006) * step(fract(uv.x * 24.0), 0.05) * step(0.04, uv.x) * step(uv.x, 0.96);
  col = mix(col, uColorInk, oscAxisTicks * 0.25);

  col = compositeOscWave(
    col, uv, uTime * uPlugged + (1.0 - uPlugged) * 12.5,
    uOscCfg, uOscCfg.y, uOscWidthPx * scale,
    uResolution, uColorAccent, 1.0, 1.2, isLight
  );

  // 6. Bottom-right VU // dB dual-channel segmented level meter
  vec2 vuOrigin = vec2(0.68, 0.095);
  vec2 vuSize = vec2(0.26, 0.046);
  if (uv.x > vuOrigin.x && uv.x < vuOrigin.x + vuSize.x && uv.y > vuOrigin.y && uv.y < vuOrigin.y + vuSize.y) {
    vec2 luv = (uv - vuOrigin) / vuSize;
    float segCount = 24.0;
    float segX = fract(luv.x * segCount);
    float segIdx = floor(luv.x * segCount) / segCount;
    float row = step(0.54, luv.y);
    float inBar = step(0.18, segX) * step(segX, 0.84) * (step(0.08, luv.y) * step(luv.y, 0.42) + step(0.58, luv.y) * step(luv.y, 0.92));

    float tVu = uTime * uPlugged + (1.0 - uPlugged) * 4.2;
    float lvl0 = 0.56 + 0.16 * sin(tVu * 2.7) + 0.09 * sin(tVu * 6.3 + 1.1) + 0.05 * (valueNoise(vec2(tVu * 5.0, 1.0)) - 0.5);
    float lvl1 = 0.50 + 0.18 * sin(tVu * 2.3 + 0.8) + 0.10 * cos(tVu * 5.7) + 0.05 * (valueNoise(vec2(tVu * 4.5, 4.0)) - 0.5);
    float lvl = mix(lvl0, lvl1, row);

    float lit = step(segIdx, lvl);
    float isPeak = step(0.75, segIdx);
    vec3 offCol = mix(uColorBg, uColorInk, 0.14);
    vec3 onCol = mix(uColorInk * 0.85, uColorAccent, isPeak * 0.95 + 0.25);
    col = mix(col, mix(offCol, onCol, lit), inBar * 0.92);
  }

  col = applyGrade(col, uv, uGrade, uVignette);
  fragColor = vec4(col, 1.0);
}
