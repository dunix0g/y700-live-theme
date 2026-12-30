// Aspect-corrected polar coordinates (00° at top, clockwise) and 3x3 Sobel contour detector.

vec2 toPolarCW(vec2 uv, vec2 focus, float aspect) {
  vec2 d = vec2((uv.x - focus.x) * aspect, uv.y - focus.y);
  float r = length(d);
  // Clockwise angle from positive Y (00° = top, 0.25 = right, 0.5 = bottom, 0.75 = left)
  float ang = atan(d.x, d.y);
  float ang01 = fract(ang / 6.28318530718);
  return vec2(r, ang01);
}

float sobelEdge(sampler2D tex, vec2 uv, vec2 texel) {
  vec3 w = vec3(0.2126, 0.7152, 0.0722);
  float tl = dot(texture(tex, clamp(uv + texel * vec2(-1.0,  1.0), 0.0, 1.0)).rgb, w);
  float tc = dot(texture(tex, clamp(uv + texel * vec2( 0.0,  1.0), 0.0, 1.0)).rgb, w);
  float tr = dot(texture(tex, clamp(uv + texel * vec2( 1.0,  1.0), 0.0, 1.0)).rgb, w);
  float ml = dot(texture(tex, clamp(uv + texel * vec2(-1.0,  0.0), 0.0, 1.0)).rgb, w);
  float mr = dot(texture(tex, clamp(uv + texel * vec2( 1.0,  0.0), 0.0, 1.0)).rgb, w);
  float bl = dot(texture(tex, clamp(uv + texel * vec2(-1.0, -1.0), 0.0, 1.0)).rgb, w);
  float bc = dot(texture(tex, clamp(uv + texel * vec2( 0.0, -1.0), 0.0, 1.0)).rgb, w);
  float br = dot(texture(tex, clamp(uv + texel * vec2( 1.0, -1.0), 0.0, 1.0)).rgb, w);
  float gx = -tl - 2.0 * ml - bl + tr + 2.0 * mr + br;
  float gy = -tl - 2.0 * tc - tr + bl + 2.0 * bc + br;
  return sqrt(gx * gx + gy * gy);
}
