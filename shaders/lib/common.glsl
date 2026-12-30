// Shared math, SDF, and UV helpers for Y700 Live Theme (GLSL ES 3.00)

const float PI = 3.14159265359;
const float TAU = 6.28318530718;

float luma(vec3 c) {
  return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float smootherstep(float e0, float e1, float x) {
  float t = clamp((x - e0) / max(e1 - e0, 1e-5), 0.0, 1.0);
  return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
}

// Mechanical detent snap: crisp pull-in with a subtle 7% overshoot before locking at 1.0.
float detentSnap(float t) {
  float x = clamp(t, 0.0, 1.0);
  if (x <= 0.0) return 0.0;
  if (x >= 1.0) return 1.0;
  float s = 1.0 - exp(-7.5 * x) * cos(1.42 * PI * x);
  return mix(s, 1.0, smoothstep(0.84, 1.0, x));
}

// Aspect-preserving cover UV mapping (GL screen uv -> GL screen uv inside artwork).
vec2 coverUv(vec2 uv, vec2 targetRes, vec2 texRes) {
  float targetAspect = targetRes.x / max(targetRes.y, 1.0);
  float texAspect = texRes.x / max(texRes.y, 1.0);
  vec2 scale = vec2(1.0);
  if (targetAspect > texAspect) {
    scale.y = texAspect / targetAspect;
  } else {
    scale.x = targetAspect / texAspect;
  }
  return (uv - 0.5) * scale + 0.5;
}

float sdBox(vec2 p, vec2 b) {
  vec2 d = abs(p) - b;
  return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
}

float sdChamferBox(vec2 p, vec2 b, float c) {
  vec2 q = abs(p) - b;
  float boxD = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0);
  float diagD = (abs(p.x) + abs(p.y) - (b.x + b.y - c)) * 0.70710678;
  return max(boxD, diagD);
}

float aaLine(float dist, float widthPx, float pxSize) {
  float halfW = 0.5 * widthPx * pxSize;
  return 1.0 - smoothstep(max(halfW - pxSize, 0.0), halfW + pxSize, abs(dist));
}
