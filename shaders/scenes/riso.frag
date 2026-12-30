#version 300 es
precision highp float;
precision highp int;

in vec2 vUv;
out vec4 fragColor;

uniform vec2  uResolution;
uniform float uTime;
uniform float uPlugged;
uniform vec2  uFocus;
uniform sampler2D uArtTex;
uniform float uHasArt;
uniform vec2  uArtSize;
uniform vec3  uColorBg;
uniform vec3  uColorInk;     // Spot Plate 1 (Coral Red / Cornflower)
uniform vec3  uColorAccent;  // Spot Plate 2 (Teal Blue / Apricot)
uniform vec3  uColorSub;     // Spot Plate 3 (Mustard Ochre / Mint)
uniform vec4  uGrade;
uniform float uVignette;
uniform vec4  uSceneExtra;   // x: linesPerH, y: isDarkPaper, z: misregUV, w: posterMode

#include "lib/common.glsl"
#include "lib/noise.glsl"
#include "lib/grade.glsl"
#include "lib/halftone.glsl"

// Editorial Japanese Risograph poster plate generator (3 clean spot-ink density channels).
vec3 evalPosterPlates(vec2 uv, float aspect, float t) {
  vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5);
  vec2 f = vec2((uFocus.x - 0.5) * aspect, uFocus.y - 0.5);

  // Plate 1 (Warm Coral / Primary): Bold editorial sun disc + diagonal architectural ribbon
  float dSun = length(p - f);
  float sun = 1.0 - smoothstep(0.205, 0.215, dSun);
  float sunRing = (1.0 - smoothstep(0.245, 0.252, dSun)) * smoothstep(0.232, 0.238, dSun);
  float diagBand = smoothstep(0.02, 0.0, abs((p.x + p.y * 0.65) + 0.34) - 0.085) * smoothstep(-0.32, 0.32, p.y);
  float p1 = clamp(sun * 0.90 + sunRing * 0.72 + diagBand * 0.62, 0.0, 0.96);

  // Plate 2 (Teal Blue / Structural): Bauhaus stepped sea waves + crisp vertical magazine louvers
  float waveY = -0.09 + 0.032 * sin(p.x * 5.2 + 0.4) + 0.014 * cos(p.x * 11.0);
  float sea = (1.0 - smoothstep(waveY - 0.008, waveY + 0.008, p.y)) * (0.45 + 0.45 * smoothstep(-0.48, waveY, p.y));
  float louverMask = step(-0.68, p.x) * step(p.x, -0.18) * step(-0.08, p.y) * step(p.y, 0.36);
  float louverStripes = smoothstep(0.42, 0.48, fract((p.x + 0.68) * 14.0));
  float archD = length(p - vec2(-0.34, -0.12));
  float arch = (1.0 - smoothstep(0.32, 0.33, archD)) * step(-0.12, p.y) * 0.55;
  float p2 = clamp(sea * 0.85 + louverMask * louverStripes * 0.68 + arch, 0.0, 0.96);

  // Plate 3 (Mustard / Accent): Warm offset halftone gradient block + geometric crescent + stippled horizon glow
  float gradBlock = step(0.14, p.x) * step(p.x, 0.66) * step(-0.34, p.y) * step(p.y, 0.06)
                  * clamp((0.68 - p.x) * 1.45, 0.15, 0.82);
  float halo = exp(-dSun * 3.1) * 0.65;
  float hill = (1.0 - smoothstep(-0.24 + 0.06 * cos(p.x * 3.4 - 0.8), -0.22 + 0.06 * cos(p.x * 3.4 - 0.8), p.y)) * 0.58;
  float p3 = clamp(gradBlock + halo * 0.72 + hill, 0.0, 0.95);

  // Very subtle plugged ink-press breath
  float breath = 1.0 + 0.025 * sin(t * 0.7 * uPlugged);
  return clamp(vec3(p1, p2, p3) * breath, 0.0, 0.96);
}

vec3 extractArtPlates(vec2 uv) {
  vec2 artUv = coverUv(uv, uResolution, uArtSize);
  vec3 src = texture(uArtTex, vec2(clamp(artUv.x, 0.001, 0.999), 1.0 - clamp(artUv.y, 0.001, 0.999))).rgb;
  // Project RGB into 3 expressive Risograph ink densities
  float d1 = clamp(1.0 - src.g * 0.55 - src.b * 0.45 + (src.r - src.b) * 0.25, 0.0, 0.95);
  float d2 = clamp(1.0 - src.r * 0.65 - src.g * 0.25 + (src.b - src.r) * 0.22, 0.0, 0.95);
  float d3 = clamp(1.0 - src.b * 0.72 - src.r * 0.18 + (src.g - src.b) * 0.18, 0.0, 0.95);
  return vec3(d1, d2, d3);
}

void main() {
  vec2 uv = vUv;
  float aspect = uResolution.x / max(uResolution.y, 1.0);
  float pxY = 1.0 / max(uResolution.y, 1.0);
  float scale = uResolution.y / 952.0;

  float linesPerH = max(uSceneExtra.x, 60.0);
  float isDarkPaper = uSceneExtra.y;
  float misreg = uSceneExtra.z;

  // 1. Tactile cotton paper substrate with organic dual-scale fiber grain
  float fiber1 = fbm2(uv * vec2(aspect, 1.0) * 140.0) - 0.5;
  float fiber2 = hash12(floor(uv * uResolution * 0.5)) - 0.5;
  vec3 paper = uColorBg + vec3(0.032, 0.028, 0.022) * fiber1 + 0.016 * fiber2;

  // Margin mask (clean editorial print frame)
  vec2 margin = vec2(0.024 / aspect, 0.024);
  float inPrint = step(margin.x, uv.x) * step(uv.x, 1.0 - margin.x)
                * step(margin.y, uv.y) * step(uv.y, 1.0 - margin.y);

  // Subtle 120°-separated registration offsets (0 at rest, animated during riso_register)
  vec2 o1 = vec2( 1.0,  0.0) * misreg;
  vec2 o2 = vec2(-0.5,  0.866) * misreg;
  vec2 o3 = vec2(-0.5, -0.866) * misreg;

  vec3 dA = (uHasArt > 0.5) ? extractArtPlates(uv + o1) : evalPosterPlates(uv + o1, aspect, uTime);
  vec3 dB = (uHasArt > 0.5) ? extractArtPlates(uv + o2) : evalPosterPlates(uv + o2, aspect, uTime);
  vec3 dC = (uHasArt > 0.5) ? extractArtPlates(uv + o3) : evalPosterPlates(uv + o3, aspect, uTime);

  // 2. Rotated halftone screens (15° / 45° / 75°) + tiny paper tooth modulation
  float tooth = 1.0 + 0.08 * fiber1;
  float h1 = halftoneDot(uv + o1, aspect, 15.0, linesPerH, dA.r * tooth);
  float h2 = halftoneDot(uv + o2, aspect, 45.0, linesPerH, dB.g * tooth);
  float h3 = halftoneDot(uv + o3, aspect, 75.0, linesPerH, dC.b * tooth);

  vec3 printed = risoOverprint(paper, uColorInk, h1, uColorAccent, h2, uColorSub, h3, isDarkPaper);
  vec3 col = mix(paper, printed, inPrint);

  // 3. Four corner registration crop marks (⊕) inside margin
  vec2 cornerD = min(uv, 1.0 - uv) * vec2(aspect, 1.0);
  vec2 regCenter = vec2(0.012, 0.012);
  vec2 dReg = cornerD - regCenter;
  float regCircle = aaLine(length(dReg) - 0.0052, 1.0 * scale, pxY);
  float regCross = (aaLine(dReg.x, 1.0 * scale, pxY) + aaLine(dReg.y, 1.0 * scale, pxY)) * step(length(dReg), 0.0085);
  float regMark = clamp(max(regCircle, regCross), 0.0, 1.0);
  vec3 markCol = mix(uColorInk, uColorAccent, 0.5);
  col = mix(col, markCol, regMark * 0.55);

  col = applyGrade(col, uv, uGrade, uVignette);
  fragColor = vec4(col, 1.0);
}
