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
uniform vec3  uAccentTo;
uniform vec3  uBgTo;
uniform vec3  uInkTo;
uniform vec3  uSubTo;

#include "lib/common.glsl"
#include "lib/noise.glsl"
#include "lib/halftone.glsl"

// Project an RGB sample into 3 Risograph spot-ink densities matching scenes/riso.frag
vec3 extractPlates(vec3 src, float isDarkPaper) {
  if (isDarkPaper > 0.5) {
    float lum = luma(src);
    float d1 = clamp(src.b * 0.65 + src.r * 0.25 + lum * 0.25 - 0.10, 0.0, 0.95);
    float d2 = clamp(src.r * 0.72 + src.g * 0.22 + lum * 0.18 - 0.10, 0.0, 0.95);
    float d3 = clamp(src.g * 0.68 + src.b * 0.24 + lum * 0.20 - 0.10, 0.0, 0.95);
    return vec3(d1, d2, d3);
  }
  float d1 = clamp(1.0 - src.g * 0.55 - src.b * 0.45 + (src.r - src.b) * 0.25, 0.0, 0.95);
  float d2 = clamp(1.0 - src.r * 0.65 - src.g * 0.25 + (src.b - src.r) * 0.22, 0.0, 0.95);
  float d3 = clamp(1.0 - src.b * 0.72 - src.r * 0.18 + (src.g - src.b) * 0.18, 0.0, 0.95);
  return vec3(d1, d2, d3);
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

  vec2 uv = vUv;
  float p = clamp(uProgress, 0.0, 1.0);
  float aspect = uResolution.x / max(uResolution.y, 1.0);
  float pxY = 1.0 / max(uResolution.y, 1.0);
  float scale = uResolution.y / 952.0;
  float isDarkPaper = step(luma(uBgTo), 0.42);

  // [0.00, 0.36] Three plates breathe apart ~0.009 UV along 120-degree separation axes.
  // [0.78, 1.00] Mechanical detentSnap() snaps plates back to 0 with a crisp 7% overshoot.
  float openEnv = smootherstep(0.0, 0.36, p);
  float snapP = clamp((p - 0.78) / 0.19, 0.0, 1.0);
  float snapBack = 1.0 - detentSnap(snapP);
  float regScale = openEnv * snapBack * (1.0 - smoothstep(0.96, 1.0, p));

  // Subtle rhythmic press breathing while plates are separated
  float pressBreath = 1.0 + 0.08 * sin(p * PI * 4.0) * smoothstep(0.10, 0.36, p) * (1.0 - smoothstep(0.74, 0.82, p));
  float misreg = 0.0092 * regScale * pressBreath;

  vec2 aspectVec = vec2(1.0 / aspect, 1.0);
  vec2 o1 = vec2( 1.0,  0.0) * misreg * aspectVec * 1.25;
  vec2 o2 = vec2(-0.5,  0.8660254) * misreg * aspectVec * 1.25;
  vec2 o3 = vec2(-0.5, -0.8660254) * misreg * aspectVec * 1.25;

  vec2 uv1 = clamp(uv + o1, 0.001, 0.999);
  vec2 uv2 = clamp(uv + o2, 0.001, 0.999);
  vec2 uv3 = clamp(uv + o3, 0.001, 0.999);

  // [0.30, 0.78] Three ink drums swap staggered by 0.07
  float swap1 = smootherstep(0.30, 0.64, p);
  float swap2 = smootherstep(0.37, 0.71, p);
  float swap3 = smootherstep(0.44, 0.78, p);

  // Tactile cotton paper substrate with dual-scale fiber tooth
  float fiber1 = fbm2(uv * vec2(aspect, 1.0) * 140.0) - 0.5;
  float fiber2 = hash12(floor(uv * uResolution * 0.5)) - 0.5;
  vec3 paper = uBgTo + vec3(0.030, 0.026, 0.020) * fiber1 + 0.015 * fiber2;
  float tooth = 1.0 + 0.08 * fiber1;

  // Sample From and To plates at the 3 misregistered offsets
  vec3 f1 = texture(uFrom, uv1).rgb;
  vec3 f2 = texture(uFrom, uv2).rgb;
  vec3 f3 = texture(uFrom, uv3).rgb;
  vec3 t1 = texture(uTo, uv1).rgb;
  vec3 t2 = texture(uTo, uv2).rgb;
  vec3 t3 = texture(uTo, uv3).rgb;

  float d1From = extractPlates(f1, isDarkPaper).r;
  float d2From = extractPlates(f2, isDarkPaper).g;
  float d3From = extractPlates(f3, isDarkPaper).b;

  float d1To = extractPlates(t1, isDarkPaper).r;
  float d2To = extractPlates(t2, isDarkPaper).g;
  float d3To = extractPlates(t3, isDarkPaper).b;

  float m1 = mix(d1From, d1To, swap1);
  float m2 = mix(d2From, d2To, swap2);
  float m3 = mix(d3From, d3To, swap3);

  // 15 / 45 / 75 degree fine editorial halftone screens (called in uniform control flow for fwidth)
  float linesPerH = 144.0;
  float h1 = halftoneDot(uv1, aspect, 15.0, linesPerH, m1 * tooth);
  float h2 = halftoneDot(uv2, aspect, 45.0, linesPerH, m2 * tooth);
  float h3 = halftoneDot(uv3, aspect, 75.0, linesPerH, m3 * tooth);

  // Blend continuous spot-ink plate density with restrained micro-halftone grain
  // so 120-deg plate misregistration stays crisp without coarse polka-dot moire
  float p1 = mix(m1 * 0.84, h1, 0.36);
  float p2 = mix(m2 * 0.84, h2, 0.36);
  float p3 = mix(m3 * 0.84, h3, 0.36);

  vec3 printed = risoOverprint(paper, uInkTo, p1, uAccentTo, p2, uSubTo, p3, isDarkPaper);

  // Keep clean misregistered RGB plate body so From artwork stays legible during breathing
  vec3 fromSplit = vec3(f1.r, f2.g, f3.b);
  vec3 toSplit   = vec3(t1.r, t2.g, t3.b);
  float avgSwap = (swap1 + swap2 + swap3) / 3.0;

  // Ramp into refined Risograph print over [0, 0.34], hold through drum swaps, resolve to To over [0.76, 0.96]
  float enterScreen = smootherstep(0.0, 0.34, p);
  float exitScreen  = smootherstep(0.76, 0.96, p);
  float screenWeight = enterScreen * (1.0 - exitScreen);

  vec3 bodyBase = mix(fromSplit, toSplit, avgSwap);
  // Balance 66% refined Riso overprint with 34% misregistered tonal plate anchor for clean restraint
  vec3 col = mix(bodyBase, printed, screenWeight * 0.66);

  // Editorial corner registration crop marks matching scenes/riso.frag during transition
  vec2 cornerD = min(uv, 1.0 - uv) * vec2(aspect, 1.0);
  vec2 regCenter = vec2(0.012, 0.012);
  vec2 dReg = cornerD - regCenter;
  float regCircle = aaLine(length(dReg) - 0.0052, 1.0 * scale, pxY);
  float regCross = (aaLine(dReg.x, 1.0 * scale, pxY) + aaLine(dReg.y, 1.0 * scale, pxY)) * step(length(dReg), 0.0085);
  float regMark = clamp(max(regCircle, regCross), 0.0, 1.0);
  col = mix(col, mix(uInkTo, uAccentTo, 0.5), regMark * 0.50 * screenWeight);

  // +2.5% paper-white impression micro-flash at the exact mechanical lock-in moment
  float flashD = (p - 0.90) / 0.028;
  float lockFlash = exp(-(flashD * flashD)) * 0.025 * (1.0 - smoothstep(0.95, 0.995, p));
  col += vec3(1.0, 0.99, 0.96) * lockFlash;

  // Final settle onto exact unshifted uTo
  vec3 exactTo = texture(uTo, uv).rgb;
  col = mix(col, exactTo, smootherstep(0.93, 0.995, p));

  fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
