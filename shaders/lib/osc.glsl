// Shared OSC // PHI waveform generator used identically by telemetry.frag and osc_line.frag.
// Guarantees pixel-exact continuity when the sweeping transition beam settles into telemetry.

float evalOscWave(float x, float t, vec4 oscCfg, float ampOverride) {
  float y0 = oscCfg.x;
  float freq = oscCfg.z;
  float speed = oscCfg.w;
  float phase = t * speed * 6.28318530718;
  float env = 0.86 + 0.14 * sin(x * 3.14159265359);
  float w1 = sin(x * freq * 6.28318530718 + phase);
  float w2 = 0.26 * sin(x * freq * 2.0 * 6.28318530718 - 1.35 * phase + 0.75);
  return y0 + ampOverride * env * (w1 + w2);
}

float evalOscGhost(float x, float t, vec4 oscCfg, float ampOverride) {
  float y0 = oscCfg.x;
  float freq = oscCfg.z;
  float speed = oscCfg.w;
  float phase = t * speed * 6.28318530718;
  float env = 0.86 + 0.14 * sin(x * 3.14159265359);
  return y0 + ampOverride * 0.58 * env * cos(x * (freq * 1.5) * 6.28318530718 - 0.7 * phase);
}

vec3 compositeOscWave(
  vec3 baseCol,
  vec2 uv,
  float t,
  vec4 oscCfg,
  float ampOverride,
  float widthPx,
  vec2 res,
  vec3 accentCol,
  float glowMult,
  float xHead,
  float isLightBg
) {
  float pxY = 1.0 / max(res.y, 1.0);
  float aspect = res.x / max(res.y, 1.0);
  float dx = 1.5 / max(res.x, 1.0);

  // Horizontal head mask (xHead >= 1.15 means full resident trace)
  float headMask = 1.0 - smoothstep(xHead - 0.012, xHead + 0.004, uv.x);

  // Secondary quadrature ghost harmonic
  float yg = evalOscGhost(uv.x, t, oscCfg, ampOverride);
  float yg2 = evalOscGhost(uv.x + dx, t, oscCfg, ampOverride);
  float slopeG = (yg2 - yg) / (dx * aspect);
  float distG = abs(uv.y - yg) / sqrt(1.0 + slopeG * slopeG);
  float ghostLine = (1.0 - smoothstep(0.45 * pxY, 1.35 * pxY, distG)) * 0.24 * headMask;

  // Primary OSC // PHI trace with slope-compensated perpendicular distance
  float y1 = evalOscWave(uv.x, t, oscCfg, ampOverride);
  float y2 = evalOscWave(uv.x + dx, t, oscCfg, ampOverride);
  float slope = (y2 - y1) / (dx * aspect);
  float dist = abs(uv.y - y1) / sqrt(1.0 + slope * slope);

  float halfW = 0.5 * widthPx * pxY;
  float core = 1.0 - smoothstep(max(halfW - 0.7 * pxY, 0.0), halfW + 0.9 * pxY, dist);
  float innerGlow = exp(-dist / (max(widthPx * 3.0, 4.0) * pxY)) * 0.34 * glowMult;
  float outerGlow = exp(-dist / (max(widthPx * 11.0, 14.0) * pxY)) * 0.14 * glowMult;

  vec3 col = baseCol;
  if (isLightBg > 0.5) {
    col = mix(col, accentCol, ghostLine);
    col = mix(col, accentCol, clamp(innerGlow * 0.45 * headMask, 0.0, 0.6));
    col = mix(col, accentCol, core * headMask);
  } else {
    col += accentCol * ghostLine;
    col += accentCol * (innerGlow + outerGlow) * headMask;
    vec3 hotCore = mix(accentCol, vec3(1.0, 0.96, 0.88), clamp(0.32 + 0.35 * (glowMult - 1.0), 0.0, 0.82));
    col = mix(col, hotCore, core * headMask);
  }

  // Luminous oscilloscope beam tip while actively sweeping
  if (xHead < 1.05) {
    vec2 tipPos = vec2(xHead, evalOscWave(xHead, t, oscCfg, ampOverride));
    vec2 dTip = (uv - tipPos) * vec2(aspect, 1.0);
    float rTip = length(dTip);
    float tipSpot = exp(-rTip / (14.0 * pxY)) * 0.95 + exp(-rTip / (42.0 * pxY)) * 0.35;
    float activeTip = smoothstep(0.0, 0.04, xHead) * (1.0 - smoothstep(0.96, 1.04, xHead));
    col += mix(accentCol, vec3(1.0, 0.98, 0.92), 0.65) * tipSpot * activeTip;
  }

  return col;
}
