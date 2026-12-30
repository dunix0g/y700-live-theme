#version 300 es
precision highp float;
precision highp int;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uFrom;
uniform sampler2D uTo;
uniform float uProgress;
uniform vec2  uResolution;
uniform vec2  uLogicalSize;
uniform vec4  uParams[2];

#include "lib/common.glsl"
#include "lib/bayer.glsl"

// Sample texture snapped strictly to integer logical-block centers (zero bilinear blur)
vec3 sampleStepped(sampler2D tex, ivec2 cell, vec2 grid, int blk) {
  ivec2 bCell = (cell / blk) * blk;
  vec2 centerUv = (min(vec2(bCell) + 0.5 * float(blk), grid - 0.5)) / grid;
  return texture(tex, clamp(centerUv, 0.0005, 0.9995)).rgb;
}

// Bayer 4x4 ordered color quantization for authentic indexed-palette collapse
vec3 ditherQuantize(vec3 col, float bayer, float levels) {
  vec3 q = floor(col * levels + (bayer - 0.5)) / levels;
  return clamp(q, 0.0, 1.0);
}

void main() {
  if (uProgress <= 0.0001) {
    fragColor = texture(uFrom, vUv);
    return;
  }
  if (uProgress >= 0.9999) {
    fragColor = texture(uTo, vUv);
    return;
  }

  float p = clamp(uProgress, 0.0, 1.0);
  bool isReverse = (uParams[0].x > 0.5);

  vec2 grid = max(uLogicalSize, vec2(1.0));
  ivec2 iGrid = ivec2(grid);
  ivec2 cell = clamp(ivec2(floor(vUv * grid)), ivec2(0), iGrid - 1);
  float b = bayer4x4(cell);

  vec3 col;

  if (!isReverse) {
    // FORWARD: HD uFrom -> stepped logical-grid collapse -> Bayer 4x4 crisp flip -> Pixel uTo
    int fromBlk = 1;
    if (p >= 0.28) {
      fromBlk = 4;
    } else if (p >= 0.17) {
      fromBlk = 2;
    }

    vec3 rawFrom = texture(uFrom, vUv).rgb;
    vec3 steppedFrom = sampleStepped(uFrom, cell, grid, fromBlk);

    // Crisp Bayer-thresholded snap from continuous HD uFrom into 1x1 logical grid over [0, 0.12]
    float snapMask = step(b, clamp(p / 0.12, 0.0, 1.0));
    vec3 collapsedFrom = mix(rawFrom, steppedFrom, snapMask);

    // Ordered Bayer palette quantization intensifies as blocks coarsen
    float quantAmt = smootherstep(0.08, 0.36, p);
    float levels = mix(24.0, 7.0, quantAmt);
    collapsedFrom = mix(collapsedFrom, ditherQuantize(collapsedFrom, b, levels), quantAmt * 0.85);

    // Target pixel art refines from 4x4 -> 2x2 -> 1x1 crisp logical cells
    int toBlk = 1;
    if (p < 0.54) {
      toBlk = 4;
    } else if (p < 0.72) {
      toBlk = 2;
    }
    vec3 steppedTo = sampleStepped(uTo, cell, grid, toBlk);

    // Crisp cell-by-cell Bayer 4x4 flip with bottom-up rooftop priority bias (low vUv.y flips first)
    float flipP = clamp((p - 0.32) / 0.52, 0.0, 1.0);
    float yBias = vUv.y * 0.38;
    float thresh = clamp(b * 0.62 + yBias, 0.001, 0.999);
    float showTo = step(thresh, flipP * 1.02);

    col = mix(collapsedFrom, steppedTo, showTo);

    // Exact native handoff only at the final 4% (identity for GL_NEAREST pixel FBOs)
    if (p > 0.95) {
      col = mix(col, texture(uTo, vUv).rgb, smoothstep(0.95, 0.999, p));
    }
  } else {
    // REVERSE (:reverse): Pixel rooftop uFrom -> Bayer deconstruct -> multi-stage refinement into HD uTo
    int fromBlk = 1;
    if (p >= 0.22) {
      fromBlk = 4;
    } else if (p >= 0.11) {
      fromBlk = 2;
    }
    vec3 steppedFrom = sampleStepped(uFrom, cell, grid, fromBlk);

    // Target HD artwork steps down from coarse logical blocks 4 -> 2 -> 1 -> full native HD
    int toBlk = 1;
    if (p < 0.52) {
      toBlk = 4;
    } else if (p < 0.67) {
      toBlk = 2;
    }
    vec3 steppedTo = sampleStepped(uTo, cell, grid, toBlk);
    vec3 hdTo = texture(uTo, vUv).rgb;

    // Subtle Bayer palette dithering on coarse uTo that relaxes as it refines
    float quantAmt = 1.0 - smootherstep(0.55, 0.82, p);
    vec3 styledTo = mix(steppedTo, ditherQuantize(steppedTo, b, 9.0), quantAmt * 0.55);

    // Crisp sub-grid dissolve from 1x1 logical cells into native HD uTo over [0.78, 0.96]
    float hdMask = step(b, clamp((p - 0.78) / 0.16, 0.0, 1.0));
    vec3 refinedTo = mix(styledTo, hdTo, hdMask);
    refinedTo = mix(refinedTo, hdTo, smoothstep(0.92, 0.995, p));

    // Bayer 4x4 deconstruction flip (sky opens first, rooftop parapet dissolves last)
    float flipP = clamp((p - 0.24) / 0.48, 0.0, 1.0);
    float yBias = (1.0 - vUv.y) * 0.36;
    float thresh = clamp(b * 0.64 + yBias, 0.001, 0.999);
    float showTo = step(thresh, flipP * 1.02);

    col = mix(steppedFrom, refinedTo, showTo);
  }

  fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
