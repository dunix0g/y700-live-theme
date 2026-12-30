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
uniform vec3  uAccentTo;
uniform vec3  uBgTo;
uniform vec3  uInkTo;
uniform vec3  uSubTo;

#include "lib/common.glsl"
#include "lib/noise.glsl"
#include "lib/polar.glsl"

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

  vec3 fromCol = texture(uFrom, uv).rgb;
  vec3 toCol   = texture(uTo, uv).rgb;

  // Clockwise polar coordinates anchored at uFocusTo (00 deg = top)
  vec2 d = vec2((uv.x - uFocusTo.x) * aspect, uv.y - uFocusTo.y);
  vec2 pol = toPolarCW(uv, uFocusTo, aspect);
  float r = pol.x;
  float ang = pol.y; // 0..1 clockwise

  // Sweep arm completes 360 deg + 38 deg phosphor tail fade-out cleanly before p = 0.92
  float trailSpan = 38.0 / 360.0; // 0.10556 turns (38 degrees)
  float sweepProg = smootherstep(0.0, 0.90, p) * 1.15;

  float startEnv = smoothstep(0.0, 0.045, p);
  float endEnv   = 1.0 - smoothstep(0.88, 0.985, p);
  float activeEnv = startEnv * endEnv;

  // Non-wrapping signed angular distance behind the clockwise sweep arm
  float delta = sweepProg - ang;

  // Radius-compensated angular softness so the leading arm stays razor-sharp to screen corners
  float angWidth = (1.5 * scale * pxY) / max(r, 0.015) / TAU;
  float sweptRaw = smoothstep(-angWidth * 2.2, angWidth * 1.8, delta) * startEnv;

  // Soft 2.5px feather along the 000-deg north origin seam while the sweep is open (sweepProg < 0.98)
  float northOriginActive = startEnv * (1.0 - smoothstep(0.92, 1.02, sweepProg));
  float nearNorthOrigin = step(0.012, d.y) * (1.0 - smoothstep(0.004, 0.012, abs(d.x)))
                        * smoothstep(0.04, 0.12, sweepProg) * northOriginActive;
  float northFeather = smoothstep(-2.8 * scale * pxY, 2.8 * scale * pxY, d.x);
  sweptRaw = mix(sweptRaw, northFeather, nearNorthOrigin);

  // Smooth the pole at uFocusTo to avoid any 1px singularity
  float swept = mix(smoothstep(0.04, 0.22, p), sweptRaw, smoothstep(0.003, 0.012, r));
  swept = mix(swept, 1.0, smoothstep(0.86, 0.94, p));

  vec3 col = mix(fromCol, toCol, swept);

  // 38-degree phosphor afterglow wedge behind the clockwise arm
  float inTrail = smoothstep(-angWidth * 1.5, angWidth * 2.0, delta)
                * (1.0 - smoothstep(trailSpan * 0.18, trailSpan * 1.05, delta))
                * startEnv;
  float trailDecay = exp(-max(delta, 0.0) / (trailSpan * 0.34)) * inTrail;

  // Sobel edge extraction of uFrom transformed into amber -> cyan phosphor contours
  vec2 texel = (1.35 * scale) / max(uResolution, vec2(1.0));
  float edge = sobelEdge(uFrom, uv, texel);
  float contour = smoothstep(0.09, 0.38, edge);

  vec3 amberCol = uAccentTo;
  vec3 cyanPhosphor = vec3(0.24, 0.84, 0.80);
  vec3 phosphorCol = mix(amberCol, cyanPhosphor, smoothstep(0.008, trailSpan * 0.85, max(delta, 0.0)));

  // Subtle phosphor wash + vivid contour wireframe inside the 38-degree afterglow
  col += phosphorCol * (trailDecay * 0.12);
  col = mix(col, mix(col, phosphorCol, 0.85) + phosphorCol * 0.35, clamp(contour * trailDecay * 1.15, 0.0, 1.0));

  // Crisp leading radar sweep beam ray (constant physical pixel width)
  float armAngleRad = (ang - sweepProg) * TAU;
  float onForwardRay = step(0.0, cos(armAngleRad));
  float perpDist = abs(sin(armAngleRad)) * r;
  float armCore = aaLine(perpDist, 1.8 * scale, pxY) * onForwardRay;
  float armHalo = exp(-perpDist / (9.0 * scale * pxY)) * onForwardRay * 0.42;
  float armAlive = startEnv * (1.0 - smoothstep(0.98, 1.05, sweepProg));
  vec3 hotArm = mix(amberCol, vec3(1.0, 0.96, 0.86), 0.52);
  col += amberCol * armHalo * armAlive;
  col = mix(col, hotArm, clamp(armCore * armAlive * 0.92, 0.0, 1.0));

  // Converging polar range rings & 15-degree tick marks locking into uFocusTo
  float shrink = mix(1.06, 0.86, smootherstep(0.10, 0.95, p));
  float r1 = 0.13 * shrink;
  float r2 = 0.27 * shrink;
  float r3 = 0.44 * shrink;
  float r4 = 0.65 * shrink;

  float rings = aaLine(r - r1, 1.2 * scale, pxY) * 0.55
              + aaLine(r - r2, 1.1 * scale, pxY) * step(0.32, fract(ang * 48.0)) * 0.48
              + aaLine(r - r3, 1.2 * scale, pxY) * 0.42
              + aaLine(r - r4, 1.0 * scale, pxY) * step(0.42, fract(ang * 72.0)) * 0.34;

  // Degree ticks around r3
  float degFrac = fract(ang * 24.0);
  float degLine = 1.0 - smoothstep(0.0, 0.045, min(degFrac, 1.0 - degFrac));
  float tickBand = step(r3 - 0.010, r) * step(r, r3 + 0.012);
  float ticks = degLine * tickBand * 0.55;

  float reticleBoost = 0.32 + 0.68 * max(trailDecay, armAlive * armHalo);
  vec3 reticleCol = mix(mix(uInkTo, cyanPhosphor, 0.35), amberCol, trailDecay * 0.75);
  col = mix(col, reticleCol, clamp((rings + ticks) * reticleBoost * activeEnv * 0.65, 0.0, 0.78));

  // Restrained 1px tactical 000-deg north-bearing datum hairline while the sweep is open
  // so the 12-o'clock origin reads as an intentional radar bearing index line
  float northRayMask = step(0.012, d.y) * smoothstep(0.03, 0.10, sweepProg) * northOriginActive;
  float northHairline = aaLine(d.x, 1.15 * scale, pxY) * northRayMask;
  float northTickDist = (fract(d.y * 18.0) - 0.5) / 18.0;
  float northTicks = aaLine(northTickDist, 1.0 * scale, pxY)
                   * step(abs(d.x), 0.0055) * northRayMask;
  float northNotch = aaLine(d.x, 1.8 * scale, pxY)
                   * step(r3 - 0.016, d.y) * step(d.y, r3 + 0.022) * northRayMask;
  vec3 datumCol = mix(mix(uInkTo, cyanPhosphor, 0.45), vec3(0.88, 0.93, 0.96), 0.35);
  col = mix(col, datumCol, clamp(northHairline * 0.62 + northTicks * 0.38, 0.0, 0.72));
  col = mix(col, amberCol, clamp(northNotch * 0.85, 0.0, 0.85));

  // Small focal lock ping at uFocusTo
  float poleGlow = exp(-r / (14.0 * scale * pxY)) * 0.45 * activeEnv;
  col += amberCol * poleGlow;

  col = mix(col, toCol, smootherstep(0.92, 0.995, p));
  fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
