// Classic rotated-angle halftone dot screen (15° / 45° / 75°) and Risograph spot-ink overprint.
// Reference: standard 3-plate halftone screen separation angles (15, 45, 75 degrees).

float halftoneDot(vec2 uv, float aspect, float angleDeg, float linesPerH, float density) {
  float rad = radians(angleDeg);
  float c = cos(rad);
  float s = sin(rad);
  vec2 p = vec2(uv.x * aspect, uv.y);
  vec2 rotP = mat2(c, -s, s, c) * p * linesPerH;
  vec2 cell = fract(rotP) - 0.5;
  float dist = length(cell);
  float radius = sqrt(clamp(density, 0.0, 1.0)) * 0.56;
  float aa = max(fwidth(dist), 0.04);
  return 1.0 - smoothstep(radius - aa, radius + aa, dist);
}

// Translucent Risograph spot-ink blending supporting both light cotton stock and deep indigo stock.
vec3 risoOverprint(
  vec3 paper,
  vec3 ink1, float d1,
  vec3 ink2, float d2,
  vec3 ink3, float d3,
  float isDarkPaper
) {
  vec3 col = paper;
  if (isDarkPaper > 0.5) {
    // Opaque-luminous soy ink over dark stock with subtle ink-layer mixing
    col = mix(col, mix(col, ink1, 0.88), d1 * 0.82);
    col = mix(col, mix(col, ink2, 0.86) + ink2 * 0.08 * d1, d2 * 0.84);
    col = mix(col, mix(col, ink3, 0.90) + ink3 * 0.06 * d2, d3 * 0.82);
  } else {
    // Subtractive soy-ink overprint absorption over warm paper
    vec3 m1 = mix(vec3(1.0), mix(vec3(0.95), ink1, 0.90), d1 * 0.88);
    vec3 m2 = mix(vec3(1.0), mix(vec3(0.95), ink2, 0.90), d2 * 0.88);
    vec3 m3 = mix(vec3(1.0), mix(vec3(0.95), ink3, 0.86), d3 * 0.82);
    col = paper * m1 * m2 * m3;
    // Slight vibrant soy-ink pigment lift so midtones never muddy
    col = mix(col, col + 0.06 * (ink1 * d1 + ink2 * d2 + ink3 * d3), 0.35);
  }
  return clamp(col, 0.0, 1.0);
}
