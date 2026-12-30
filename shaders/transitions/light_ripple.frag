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
uniform vec2  uFocusFrom;
uniform vec2  uFocusTo;
uniform vec3  uAccentTo;
uniform vec3  uBgTo;
uniform vec3  uInkTo;
uniform vec3  uSubTo;

#include "lib/common.glsl"
#include "lib/noise.glsl"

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

  // Aspect-corrected vector from uFocusTo + organic FBM non-circular wavefront distortion
  vec2 d = (uv - uFocusTo) * vec2(aspect, 1.0);
  float dist = length(d);
  vec2 rad = (dist > 1e-4) ? (d / dist) : vec2(1.0, 0.0);
  vec2 tanDir = vec2(-rad.y, rad.x);

  vec2 pAspect = uv * vec2(aspect, 1.0);
  float warp1 = fbm2(pAspect * 3.0 + vec2(0.8, 1.7));
  float warp2 = fbm2(pAspect * 6.4 - vec2(2.3, 0.9));
  float organicDist = dist + (warp1 - 0.5) * 0.25 + (warp2 - 0.5) * 0.09;

  // Dual wavefronts:
  // 1) Outer wavefront: shifts white-balance / color temperature of uFrom first (keeping old brushwork)
  float tempFrontR = mix(-0.18, 2.38, smootherstep(0.0, 0.80, p));
  float tempMask = (1.0 - smoothstep(tempFrontR - 0.24, tempFrontR + 0.16, organicDist))
                 * smoothstep(0.0, 0.06, p);

  // 2) Inner wavefront: reveals uTo behind directional-stretched FBM gouache brushstrokes
  float brushFrontR = mix(-0.34, 2.30, smootherstep(0.10, 0.96, p));

  // Directional-stretched gouache bristle noise (angled gallery stroke + tangential swirl around light)
  vec2 brushAxis = normalize(mix(vec2(0.906, 0.423), tanDir, 0.42));
  vec2 brushPerp = vec2(-brushAxis.y, brushAxis.x);
  vec2 brushCoord = vec2(dot(pAspect, brushAxis) * 4.2, dot(pAspect, brushPerp) * 23.0);
  float bristle = fbm2(brushCoord + vec2(3.7, 1.9));
  float fineBristle = valueNoise(brushCoord * vec2(1.6, 2.8) + vec2(7.1, 2.4));
  float brushTex = bristle * 0.72 + fineBristle * 0.28;

  float brushEdge = organicDist + (brushTex - 0.5) * 0.34;
  float revealMask = (1.0 - smoothstep(brushFrontR - 0.09, brushFrontR + 0.05, brushEdge))
                   * smoothstep(0.0, 0.12, p);
  revealMask = mix(revealMask, 1.0, smoothstep(0.92, 0.992, p));

  // Gentle optical refraction ripple right on the advancing crest (vanishes at p=0 and p=1)
  float crest = revealMask * (1.0 - revealMask) * 4.0;
  float refractAmp = 0.0042 * crest * (1.0 - smoothstep(0.88, 0.99, p));
  vec2 uvFromSample = clamp(uv - rad * vec2(1.0 / aspect, 1.0) * refractAmp, 0.001, 0.999);
  vec2 uvToSample   = clamp(uv + rad * vec2(1.0 / aspect, 1.0) * (refractAmp * 0.55), 0.001, 0.999);

  vec3 fromCol = texture(uFrom, uvFromSample).rgb;
  vec3 toCol   = texture(uTo, uvToSample).rgb;

  // Color-temperature & atmospheric white-balance pre-grading of uFrom in outer wave band
  vec3 targetMood = mix(uBgTo, mix(uAccentTo, uInkTo, 0.45), 0.38);
  float moodY = max(luma(targetMood), 0.16);
  vec3 wbTint = clamp(targetMood / moodY, vec3(0.55), vec3(1.45));
  float targetIsDark = 1.0 - smoothstep(0.24, 0.62, luma(uBgTo));

  vec3 tonedFrom = fromCol * mix(vec3(1.0), wbTint, 0.54);
  // Cool / twilight-to-night exposure & shadow mood shift while preserving old strokes
  tonedFrom = mix(
    tonedFrom,
    tonedFrom * vec3(0.74, 0.81, 0.97) + uBgTo * 0.18,
    targetIsDark * 0.56
  );
  // Warm / night-to-day atmospheric lift when transitioning toward daylight
  tonedFrom = mix(
    tonedFrom,
    tonedFrom * vec3(1.08, 1.04, 0.96) + uAccentTo * 0.08,
    (1.0 - targetIsDark) * 0.42
  );
  vec3 preTonedFrom = mix(fromCol, clamp(tonedFrom, 0.0, 1.0), tempMask);

  // Subtle luminous glaze right along the leading color-temperature wave
  float tempDelta = (organicDist - tempFrontR) / 0.11;
  float tempCrest = exp(-(tempDelta * tempDelta))
                  * smoothstep(0.0, 0.08, p)
                  * (1.0 - smoothstep(0.74, 0.94, p));
  vec3 lightGlaze = mix(uAccentTo, uInkTo, 0.50);
  preTonedFrom += lightGlaze * tempCrest * 0.11;

  // Reveal uTo with directional gouache brush edge + delicate translucent pigment bloom
  vec3 col = mix(preTonedFrom, toCol, revealMask);
  col += lightGlaze * crest * (0.08 + 0.09 * fineBristle) * (1.0 - smoothstep(0.88, 0.99, p));

  // Final settle onto exact unrefracted uTo
  col = mix(col, texture(uTo, uv).rgb, smootherstep(0.93, 0.995, p));
  fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
