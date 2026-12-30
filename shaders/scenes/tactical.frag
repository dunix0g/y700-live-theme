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
uniform vec3  uColorInk;     // Structural linework
uniform vec3  uColorAccent;  // Single-point tactical amber highlight
uniform vec3  uColorSub;     // Panel fill
uniform vec4  uGrade;
uniform float uVignette;
uniform vec4  uSceneExtra;   // x: isDay

#include "lib/common.glsl"
#include "lib/noise.glsl"
#include "lib/grade.glsl"

void main() {
  vec2 uv = vUv;
  float aspect = uResolution.x / max(uResolution.y, 1.0);
  float pxY = 1.0 / max(uResolution.y, 1.0);
  float scale = uResolution.y / 952.0;
  float isLight = step(0.5, luma(uColorBg));

  vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5);
  float grain = (hash12(floor(uv * uResolution)) - 0.5) * 0.016;
  vec3 col = uColorBg + grain;

  // Fine tactical dot-matrix subgrid
  vec2 dotGrid = fract(uv * vec2(aspect, 1.0) * 32.0) - 0.5;
  float dots = 1.0 - smoothstep(0.035, 0.075, length(dotGrid));
  col = mix(col, uColorInk, dots * (isLight > 0.5 ? 0.14 : 0.28));

  // Asymmetric chamfered modular Bento panels (strict monochrome slate/steel)
  float dLeft   = sdChamferBox(p - vec2(-0.46,  0.04), vec2(0.28, 0.36), 0.035);
  float dCenter = sdChamferBox(p - vec2( 0.04,  0.16), vec2(0.18, 0.24), 0.025);
  float dBotMid = sdChamferBox(p - vec2( 0.04, -0.22), vec2(0.18, 0.10), 0.020);
  float dRight  = sdChamferBox(p - vec2( 0.48,  0.00), vec2(0.23, 0.40), 0.038);

  float panels = min(min(dLeft, dCenter), min(dBotMid, dRight));
  float panelFill = 1.0 - smoothstep(-pxY, pxY, panels);
  col = mix(col, uColorSub + grain, panelFill * 0.88);

  // Crisp 1px chamfer borders
  float borders = aaLine(dLeft, 1.3 * scale, pxY)
                + aaLine(dCenter, 1.3 * scale, pxY)
                + aaLine(dBotMid, 1.3 * scale, pxY)
                + aaLine(dRight, 1.5 * scale, pxY);
  col = mix(col, mix(uColorInk, vec3(isLight > 0.5 ? 0.12 : 0.72), 0.35), clamp(borders, 0.0, 1.0) * 0.78);

  // Diagonal monochrome hazard micro-stripes inside bottom-middle module
  float inHazard = step(dBotMid, -0.014) * step(p.y, -0.255);
  float stripes = step(0.55, fract((p.x - p.y) * 52.0));
  col = mix(col, uColorInk, inHazard * stripes * 0.45);

  // Precision calibration scale inside left module
  float inScale = step(dLeft, -0.02) * step(abs(p.y - 0.30), 0.014);
  float ticks = step(fract(p.x * 64.0), 0.14);
  col = mix(col, mix(uColorInk, vec3(0.65), 0.25), inScale * ticks * 0.55);

  // SINGLE-POINT TACTICAL AMBER HIGHLIGHT at uFocus (right module lock reticle)
  vec2 fP = vec2((uFocus.x - 0.5) * aspect, uFocus.y - 0.5);
  vec2 dF = p - fP;
  float rF = length(dF);

  // Outer slate lock brackets
  float bDist = sdBox(dF, vec2(0.082, 0.082));
  float bracket = aaLine(bDist, 1.4 * scale, pxY) * step(0.048, max(abs(dF.x), abs(dF.y))) * step(0.042, min(abs(dF.x), abs(dF.y)));
  col = mix(col, mix(uColorInk, vec3(0.82), 0.4), bracket * 0.85);

  // Crosshair hairlines
  float ch = (aaLine(dF.x, 1.0 * scale, pxY) + aaLine(dF.y, 1.0 * scale, pxY)) * step(0.018, rF) * step(rF, 0.115);
  col = mix(col, mix(uColorInk, vec3(0.78), 0.35), clamp(ch, 0.0, 1.0) * 0.45);

  // Tactical Amber focal diamond + status bar
  float diamondD = (abs(dF.x) + abs(dF.y)) * 0.70710678;
  float diamondCore = 1.0 - smoothstep(0.008, 0.0105, diamondD);
  float diamondRing = aaLine(diamondD - 0.024, 1.5 * scale, pxY);
  float amberBar = (1.0 - smoothstep(-pxY, pxY, sdBox(dF - vec2(0.0, -0.115), vec2(0.055, 0.005))));
  float amberMask = clamp(diamondCore + diamondRing * 0.85 + amberBar * 0.9, 0.0, 1.0);
  col = mix(col, uColorAccent, amberMask);

  // Subtle amber glow around the single focal diamond
  float focalGlow = exp(-rF * 18.0) * (isLight > 0.5 ? 0.09 : 0.22);
  col += uColorAccent * focalGlow;

  // Periodic 8-second plugged amber diagnostic pulse along the active right module perimeter
  if (uPlugged > 0.5) {
    float cyc = fract(uTime / 8.0);
    float pulseWindow = smoothstep(0.0, 0.08, cyc) * (1.0 - smoothstep(0.28, 0.42, cyc));
    float scanY = mix(0.40, -0.40, clamp(cyc / 0.42, 0.0, 1.0));
    float onRightBorder = aaLine(dRight, 2.2 * scale, pxY) * exp(-abs(p.y - scanY) * 18.0);
    col = mix(col, uColorAccent, onRightBorder * pulseWindow * 0.95);
  }

  col = applyGrade(col, uv, uGrade, uVignette);
  fragColor = vec4(col, 1.0);
}
