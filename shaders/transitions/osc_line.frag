#version 300 es
precision highp float;
precision highp int;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uFrom;
uniform sampler2D uTo;
uniform float uProgress;
uniform float uTime;
uniform float uPlugged;
uniform vec2  uResolution;
uniform vec4  uOscCfg;
uniform float uOscWidthPx;
uniform vec3  uAccentTo;
uniform vec3  uBgTo;
uniform vec3  uInkTo;
uniform vec3  uSubTo;

#include "lib/common.glsl"
#include "lib/osc.glsl"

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
  float scale = uResolution.y / 952.0;
  float pxY = 1.0 / max(uResolution.y, 1.0);
  float tOsc = uTime * uPlugged + (1.0 - uPlugged) * 12.5;
  float isLightTo = step(0.5, luma(uBgTo));

  vec3 fromCol = texture(uFrom, uv).rgb;
  vec3 toCol   = texture(uTo, uv).rgb;

  // Phase 1 [0, 0.52]: sweeping oscilloscope beam head travels left -> right.
  // Continue monotonic xTravel past 1.0 so vertical zipper finishes across full frame by p ~ 0.84.
  float travelNorm = clamp(p / 0.84, 0.0, 1.0);
  float xTravel = mix(-0.03, 1.68, mix(travelNorm, smootherstep(0.0, 1.0, travelNorm), 0.45));
  float xHead = xTravel;

  // Phase 2 [0.45, 1.0]: damped cosine convergence from high-energy 0.095 -> resident uOscCfg.y
  float dampT = clamp((p - 0.45) / 0.45, 0.0, 1.0);
  float dampEnv = exp(-4.8 * dampT) * cos(2.5 * PI * dampT) * (1.0 - smoothstep(0.70, 1.0, dampT));
  float amp = max(uOscCfg.y * 0.45, uOscCfg.y + (0.095 - uOscCfg.y) * dampEnv);

  float settleT = smootherstep(0.45, 0.90, p);
  float widthPx = mix(uOscWidthPx * 2.35, uOscWidthPx, settleT) * scale;
  float glowMult = mix(2.25, 1.0, settleT);

  // Sine waveform center along which uTo unzips upward and downward
  float yTrace = evalOscWave(uv.x, tOsc, uOscCfg, amp);
  float dy = abs(uv.y - yTrace);

  // Column-local zipper opening behind xTravel
  float behindHead = smoothstep(uv.x - 0.014, uv.x + 0.014, xTravel);
  float colAge = clamp((xTravel - uv.x) / 0.56, 0.0, 1.0);
  float openDist = smootherstep(0.0, 1.0, colAge) * 1.16;

  float edgeSoft = 0.024;
  float revealMask = (1.0 - smoothstep(openDist - edgeSoft, openDist + edgeSoft, dy)) * behindHead;
  revealMask = mix(revealMask, 1.0, smoothstep(0.84, 0.90, p));

  // Desaturated cool transition front just ahead of the unzipping night telemetry
  float frontActive = behindHead * (1.0 - smoothstep(0.82, 1.0, colAge));
  float coolBand = smoothstep(openDist + 0.11, openDist + 0.008, dy)
                 * smoothstep(openDist - 0.020, openDist + 0.014, dy)
                 * frontActive;
  float fromLum = luma(fromCol);
  vec3 coolShift = mix(vec3(fromLum), vec3(0.48, 0.60, 0.74) * (fromLum * 0.85 + 0.06), 0.62);
  vec3 fromPrep = mix(fromCol, coolShift, coolBand * 0.82);

  // Delicate razor hairline glint right along the vertical zipper frontier
  float zipRim = aaLine(dy - openDist, 1.8 * scale, pxY) * frontActive;
  vec3 baseCol = mix(fromPrep, toCol, revealMask);
  baseCol += mix(uInkTo, uAccentTo, 0.45) * zipRim * 0.34;

  // Composite high-energy oscilloscope trace using exact shared lib/osc.glsl
  vec3 withBeam = compositeOscWave(
    baseCol, uv, tOsc,
    uOscCfg, amp, widthPx,
    uResolution, uAccentTo, glowMult, xHead, isLightTo
  );

  // Smooth co-located ownership handoff [0.85, 0.97] once beam matches uTo's baked resident wave
  // (Prevents 2x double-glow while keeping the wave 100% solid with zero fade-out or endpoint jump)
  float handover = smootherstep(0.85, 0.97, p);
  vec3 col = mix(withBeam, toCol, handover);

  fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
