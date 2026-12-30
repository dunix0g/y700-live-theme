#version 300 es
precision highp float;
precision highp int;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uFrom;
uniform sampler2D uTo;
uniform float uProgress;

#include "lib/common.glsl"

void main() {
  if (uProgress <= 0.0001) {
    fragColor = texture(uFrom, vUv);
    return;
  }
  if (uProgress >= 0.9999) {
    fragColor = texture(uTo, vUv);
    return;
  }

  float t = smootherstep(0.0, 1.0, clamp(uProgress, 0.0, 1.0));
  vec3 a = texture(uFrom, vUv).rgb;
  vec3 b = texture(uTo, vUv).rgb;

  // Perceptual luminance-balanced linear-light blend (avoids muddy midpoint on day/night swaps)
  float lumDiff = clamp(luma(b) - luma(a), -1.0, 1.0);
  float tBal = clamp(t + 0.06 * sin(t * PI) * (-lumDiff), 0.0, 1.0);

  vec3 col = sqrt(max(mix(a * a, b * b, tBal), 0.0));
  fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
