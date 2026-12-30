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
uniform vec3  uColorInk;
uniform vec3  uColorAccent;
uniform vec3  uColorSub;
uniform vec4  uGrade;
uniform float uVignette;

#include "lib/common.glsl"
#include "lib/noise.glsl"
#include "lib/grade.glsl"

vec3 proceduralGouache(vec2 uv, float t) {
  float aspect = uResolution.x / max(uResolution.y, 1.0);
  // Multi-stop painted sky gradient
  vec3 skyTop = uColorBg;
  vec3 skyMid = mix(uColorBg, uColorAccent, 0.52);
  vec3 skyHor = mix(uColorAccent, uColorInk, 0.45);
  vec3 col = mix(skyHor, skyMid, smoothstep(0.18, 0.62, uv.y));
  col = mix(col, skyTop, smoothstep(0.55, 0.98, uv.y));

  // Painted gouache cumulus clouds
  vec2 cloudUv = vec2(uv.x * aspect * 2.1 + t * 0.008 * uPlugged, uv.y * 2.8);
  float n1 = fbm2(cloudUv);
  float n2 = fbm2(cloudUv * 2.2 + vec2(3.1, 1.4));
  float cloudMask = smoothstep(0.46, 0.68, n1 * 0.72 + n2 * 0.28) * smoothstep(0.24, 0.44, uv.y) * (1.0 - smoothstep(0.76, 0.96, uv.y));
  vec3 cloudLit = mix(uColorInk, vec3(1.0, 0.96, 0.90), 0.35);
  vec3 cloudShade = mix(uColorSub, uColorAccent, 0.35);
  vec3 cloudCol = mix(cloudShade, cloudLit, smoothstep(0.42, 0.72, n2 + (uv.y - 0.3) * 0.5));
  col = mix(col, cloudCol, cloudMask * 0.85);

  // Soft radiant light near uFocus
  vec2 df = (uv - uFocus) * vec2(aspect, 1.0);
  float glow = exp(-length(df) * 2.4);
  col += mix(uColorAccent, vec3(1.0, 0.94, 0.84), 0.45) * glow * 0.38;

  // Layered distant painted hills
  float h1 = 0.24 + 0.055 * sin(uv.x * 5.2 + 0.6) + 0.025 * fbm2(vec2(uv.x * 7.0, 1.2));
  float h2 = 0.16 + 0.038 * cos(uv.x * 8.4 + 2.1) + 0.018 * fbm2(vec2(uv.x * 11.0, 4.7));
  col = mix(col, mix(uColorSub, uColorBg, 0.4), 1.0 - smoothstep(h1 - 0.004, h1 + 0.004, uv.y));
  col = mix(col, uColorSub * 0.58, 1.0 - smoothstep(h2 - 0.003, h2 + 0.003, uv.y));

  // Subtle hand-painted canvas grain
  float paper = (hash12(floor(uv * uResolution * 0.5)) - 0.5) * 0.022;
  return col + paper;
}

void main() {
  vec2 uv = vUv;
  float aspect = uResolution.x / max(uResolution.y, 1.0);
  vec3 col;

  if (uHasArt > 0.5) {
    vec2 artUv = coverUv(uv, uResolution, uArtSize);
    if (uPlugged > 0.5) {
      // Gentle 48-second breathing pan/zoom keeping <= 1.2% margin
      float breath = 0.5 + 0.5 * sin(uTime * 0.1309);
      float zoom = mix(1.004, 1.015, breath);
      vec2 drift = vec2(cos(uTime * 0.11), sin(uTime * 0.09)) * 0.0035;
      artUv = (artUv - 0.5) / zoom + 0.5 + drift;
    }
    artUv = clamp(artUv, 0.001, 0.999);
    // External bitmap row 0 is top of image (UNPACK_FLIP_Y_WEBGL=false == Android GLUtils)
    vec2 imgSampleUv = vec2(artUv.x, 1.0 - artUv.y);
    col = texture(uArtTex, imgSampleUv).rgb;

    if (uPlugged > 0.5) {
      vec2 df = (uv - uFocus) * vec2(aspect, 1.0);
      float pulse = 0.5 + 0.5 * sin(uTime * 0.85);
      float bloom = exp(-dot(df, df) * 5.2) * (0.028 + 0.018 * pulse);
      col += mix(uColorAccent, vec3(1.0, 0.95, 0.88), 0.5) * bloom;
    }
  } else {
    col = proceduralGouache(uv, uTime);
  }

  col = applyGrade(col, uv, uGrade, uVignette);
  fragColor = vec4(col, 1.0);
}
