// Natural color grading: luminance-preserving saturation, warm/cool shift, soft highlight shoulder.

vec3 applyGrade(vec3 col, vec2 uv, vec4 grade, float vignette) {
  float sat = grade.x;
  float expo = grade.y;
  float temp = grade.z;
  float cont = grade.w;

  // Exposure in EV
  vec3 c = col * exp2(expo);

  // Subtle natural chromatic temperature balance (-1 cool .. +1 warm)
  vec3 tint = vec3(1.0 + 0.14 * temp, 1.0 + 0.02 * temp, 1.0 - 0.15 * temp);
  c *= tint;

  // Luminance-preserving saturation
  float y = dot(c, vec3(0.2126, 0.7152, 0.0722));
  c = mix(vec3(y), c, sat);

  // Midtone-centered contrast
  c = (c - 0.5) * cont + 0.5;

  // Soft shoulder roll-off above 0.90 to prevent harsh neon clipping
  vec3 over = max(c - 0.90, 0.0);
  c = min(c, 0.90) + over / (1.0 + over * 4.0) * 0.10;

  // Gentle organic vignette
  vec2 dv = (uv - 0.5) * vec2(1.15, 1.0);
  float vig = 1.0 - vignette * dot(dv, dv) * 1.65;
  c *= clamp(vig, 0.55, 1.0);

  return clamp(c, 0.0, 1.0);
}
