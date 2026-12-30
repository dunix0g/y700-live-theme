// Y700 Live Theme · Automated WebGL2 Pixel Selftest Suite (?selftest=1)
// Validates:
// 1. All 5 scene shaders & 7 transition shader files compile cleanly (zero errors)
// 2. All 8 transition modes match FBO_From at p=0 (MSE < 1e-4) and FBO_To at p=1 (MSE < 1e-4)
// 3. osc_line (gallery:twilight -> telemetry:night) endpoint continuity:
//    - full-canvas max pixel diff at p=1.0 vs direct telemetry:night <= 1/255 + 1e-4
//    - settle smoothness RMSE(p=0.96, p=1.0) < 0.025
// 4. pixel_rooftop (pixel:dusk at 1520x952 = 4x logical 380x238):
//    - 200 aligned 4x4 physical blocks have intra-block max RGB diff === 0 (pure GL_NEAREST)
//    - at least 8 distinct palette colors present (non-blank / non-solid)

import {
  BUILTIN_SCENES,
  BUILTIN_TRANSITION_FILES,
} from './main.js';

const SELFTEST_W = 1520;
const SELFTEST_H = 952;
const FIXED_TIME = 12.5;
const FIXED_PLUGGED = 1.0;

const TRANSITION_CASES = [
  {
    mode: 'osc_line',
    from: { pack: 'gallery', variant: 'twilight', artwork: 'original_twilight_street' },
    to: { pack: 'telemetry', variant: 'night', artwork: '' },
  },
  {
    mode: 'riso_register',
    from: { pack: 'gallery', variant: 'twilight', artwork: 'cassette_sunset' },
    to: { pack: 'riso', variant: 'day', artwork: '' },
  },
  {
    mode: 'radar_sweep',
    from: { pack: 'gallery', variant: 'day', artwork: 'coastal_crossing' },
    to: { pack: 'tactical', variant: 'night', artwork: '' },
  },
  {
    mode: 'pixel_collapse',
    from: { pack: 'gallery', variant: 'twilight', artwork: 'golden_station' },
    to: { pack: 'pixel', variant: 'dusk', artwork: '' },
  },
  {
    mode: 'pixel_collapse:reverse',
    from: { pack: 'pixel', variant: 'day', artwork: '' },
    to: { pack: 'gallery', variant: 'day', artwork: 'summer_meadow' },
  },
  {
    mode: 'shadow_hour',
    from: { pack: 'pixel', variant: 'night', artwork: '' },
    to: { pack: 'pixel', variant: 'shadow', artwork: '' },
  },
  {
    mode: 'light_ripple',
    from: { pack: 'gallery', variant: 'twilight', artwork: 'painted_sunset_sea' },
    to: { pack: 'gallery', variant: 'night', artwork: 'moon_glass' },
  },
  {
    mode: 'crossfade',
    from: { pack: 'gallery', variant: 'day', artwork: 'coastal_crossing' },
    to: { pack: 'telemetry', variant: 'day', artwork: '' },
  },
];

function computeSampledMse(bufA, bufB, pixelCount, stride = 7) {
  let sumSq = 0.0;
  let samples = 0;
  const inv255 = 1.0 / 255.0;
  for (let p = 0; p < pixelCount; p += stride) {
    const idx = p * 4;
    const dr = (bufA[idx] - bufB[idx]) * inv255;
    const dg = (bufA[idx + 1] - bufB[idx + 1]) * inv255;
    const db = (bufA[idx + 2] - bufB[idx + 2]) * inv255;
    sumSq += dr * dr + dg * dg + db * db;
    samples += 1;
  }
  return sumSq / Math.max(samples * 3, 1);
}

function computeFullDiffMetrics(bufA, bufB, pixelCount) {
  let sumSq = 0.0;
  let maxAbs = 0;
  const inv255 = 1.0 / 255.0;
  const len = pixelCount * 4;
  for (let i = 0; i < len; i += 4) {
    const dr = Math.abs(bufA[i] - bufB[i]);
    const dg = Math.abs(bufA[i + 1] - bufB[i + 1]);
    const db = Math.abs(bufA[i + 2] - bufB[i + 2]);
    if (dr > maxAbs) maxAbs = dr;
    if (dg > maxAbs) maxAbs = dg;
    if (db > maxAbs) maxAbs = db;
    const fr = dr * inv255;
    const fg = dg * inv255;
    const fb = db * inv255;
    sumSq += fr * fr + fg * fg + fb * fb;
  }
  const mse = sumSq / Math.max(pixelCount * 3, 1);
  return {
    maxDiff: maxAbs * inv255,
    maxDiffByte: maxAbs,
    mse,
    rmse: Math.sqrt(mse),
  };
}

function inspectPixelNearestBlocks(buf, width, height, logicalW, logicalH) {
  const scaleX = Math.round(width / logicalW);
  const scaleY = Math.round(height / logicalH);

  // Sample 200 evenly distributed aligned 4x4 logical blocks (20 cols x 10 rows)
  const cols = 20;
  const rows = 10;
  let maxIntraDiff = 0;
  let worstBlock = null;
  let blocksChecked = 0;

  for (let r = 0; r < rows; r++) {
    const ly = Math.min(logicalH - 1, Math.floor(((r + 0.5) * logicalH) / rows));
    for (let c = 0; c < cols; c++) {
      const lx = Math.min(logicalW - 1, Math.floor(((c + 0.5) * logicalW) / cols));
      const baseX = lx * scaleX;
      const baseY = ly * scaleY;
      const baseIdx = (baseY * width + baseX) * 4;
      const r0 = buf[baseIdx];
      const g0 = buf[baseIdx + 1];
      const b0 = buf[baseIdx + 2];

      for (let dy = 0; dy < scaleY; dy++) {
        for (let dx = 0; dx < scaleX; dx++) {
          const idx = ((baseY + dy) * width + (baseX + dx)) * 4;
          const d = Math.max(
            Math.abs(buf[idx] - r0),
            Math.abs(buf[idx + 1] - g0),
            Math.abs(buf[idx + 2] - b0)
          );
          if (d > maxIntraDiff) {
            maxIntraDiff = d;
            worstBlock = { lx, ly, dx, dy, diffByte: d };
          }
        }
      }
      blocksChecked += 1;
    }
  }

  // Count distinct RGB colors across all logical pixels
  const colorSet = new Set();
  for (let ly = 0; ly < logicalH; ly++) {
    const py = ly * scaleY;
    for (let lx = 0; lx < logicalW; lx++) {
      const px = lx * scaleX;
      const idx = (py * width + px) * 4;
      const key = (buf[idx] << 16) | (buf[idx + 1] << 8) | buf[idx + 2];
      colorSet.add(key);
    }
  }

  return {
    scaleX,
    scaleY,
    blocksChecked,
    intraBlockMaxDiff: maxIntraDiff,
    worstBlock,
    uniqueColors: colorSet.size,
  };
}

function renderReportOverlay(result) {
  const overlay = document.getElementById('selftest-overlay');
  const title = document.getElementById('selftest-title');
  const badge = document.getElementById('selftest-badge');
  const summaryEl = document.getElementById('selftest-summary');
  const listEl = document.getElementById('selftest-list');

  overlay.classList.remove('hidden');
  badge.classList.remove('running', 'pass', 'fail');

  if (!result.done) {
    title.textContent = '正在运行 WebGL2 像素自检...';
    badge.textContent = 'RUNNING';
    badge.classList.add('running');
    summaryEl.innerHTML = '';
    listEl.innerHTML = '';
    return;
  }

  title.textContent = result.pass
    ? `全部像素自检通过 (${result.summary.passedChecks}/${result.summary.totalChecks})`
    : `像素自检发现异常 (${result.summary.failedChecks} 项未通过)`;
  badge.textContent = result.pass ? 'PASS' : 'FAIL';
  badge.classList.add(result.pass ? 'pass' : 'fail');

  const s = result.summary;
  const metrics = [
    {
      label: 'SHADERS COMPILED',
      value: `${s.shadersCompiled}/${s.shadersExpected} (err ${s.compileErrorCount})`,
      ok: s.compileErrorCount === 0,
    },
    {
      label: 'MAX ENDPOINT MSE',
      value: `p0=${s.max_mse_p0.toExponential(2)} p1=${s.max_mse_p1.toExponential(2)}`,
      ok: s.max_mse_p0 < 1e-4 && s.max_mse_p1 < 1e-4,
    },
    {
      label: 'OSC ENDPOINT MAX DIFF',
      value: `${s.osc_endpoint_max_diff.toFixed(5)} (settle ${s.osc_settle_rmse.toFixed(4)})`,
      ok: s.osc_endpoint_max_diff <= 1 / 255 + 1e-4 && s.osc_settle_rmse < 0.025,
    },
    {
      label: 'PIXEL NEAREST 4×4',
      value: `diff=${s.pixel_intra_block_max_diff} · ${s.pixel_unique_colors} colors`,
      ok: s.pixel_intra_block_max_diff === 0 && s.pixel_unique_colors >= 8,
    },
  ];

  summaryEl.innerHTML = metrics
    .map(
      (m) => `
      <div class="metric-box">
        <div class="metric-label">${m.label}</div>
        <div class="metric-value ${m.ok ? 'ok' : 'fail'}">${m.value}</div>
      </div>`
    )
    .join('');

  listEl.innerHTML = result.checks
    .map(
      (c) => `
      <div class="check-row">
        <span class="check-state ${c.pass ? 'ok' : 'fail'}">${c.pass ? 'PASS' : 'FAIL'}</span>
        <span class="check-name">${c.name}</span>
        <span class="check-detail">${c.detail}</span>
      </div>`
    )
    .join('');
}

export async function runSelftest(engine) {
  const tStart = performance.now();
  const checks = [];
  const compileErrors = [];

  window.__selftest = { done: false, pass: false, summary: {}, checks: [] };
  renderReportOverlay(window.__selftest);

  // Enforce deterministic 1520x952 resolution (exact 4x of 380x238)
  engine.setCanvasResolution(SELFTEST_W, SELFTEST_H);
  const pixelCount = SELFTEST_W * SELFTEST_H;

  // 1. Compile all 5 scene shaders & 7 transition files
  let shadersCompiled = 0;
  const shadersExpected = BUILTIN_SCENES.length + BUILTIN_TRANSITION_FILES.length;

  for (const scene of BUILTIN_SCENES) {
    try {
      await engine.ensureSceneProgram(scene);
      shadersCompiled += 1;
      checks.push({
        id: `compile_scene_${scene}`,
        name: `compile scene/${scene}.frag`,
        pass: true,
        detail: 'OK',
      });
    } catch (err) {
      const msg = String(err && err.message ? err.message : err);
      compileErrors.push({ shader: `scenes/${scene}.frag`, error: msg });
      checks.push({
        id: `compile_scene_${scene}`,
        name: `compile scene/${scene}.frag`,
        pass: false,
        detail: msg.slice(0, 120),
      });
    }
  }

  for (const trans of BUILTIN_TRANSITION_FILES) {
    try {
      await engine.ensureTransitionProgram(trans);
      shadersCompiled += 1;
      checks.push({
        id: `compile_transition_${trans}`,
        name: `compile transitions/${trans}.frag`,
        pass: true,
        detail: 'OK',
      });
    } catch (err) {
      const msg = String(err && err.message ? err.message : err);
      compileErrors.push({ shader: `transitions/${trans}.frag`, error: msg });
      checks.push({
        id: `compile_transition_${trans}`,
        name: `compile transitions/${trans}.frag`,
        pass: false,
        detail: msg.slice(0, 120),
      });
    }
  }

  // Preload required gallery artwork textures for deterministic pixel tests
  const artUrls = new Set();
  for (const tc of TRANSITION_CASES) {
    const fEp = engine.resolveEndpoint(tc.from);
    const tEp = engine.resolveEndpoint(tc.to);
    if (fEp.artUrl) artUrls.add(fEp.artUrl);
    if (tEp.artUrl) artUrls.add(tEp.artUrl);
  }
  await Promise.all([...artUrls].map((u) => engine.ensureArtworkTexture(u)));

  // 2. Endpoint MSE checks for all 8 transition modes
  let maxMseP0 = 0;
  let maxMseP1 = 0;
  const endpointMetrics = {};

  for (const tc of TRANSITION_CASES) {
    try {
      const fromEp = engine.resolveEndpoint(tc.from);
      const toEp = engine.resolveEndpoint(tc.to);

      // Render FBO_From and read reference blitted to screen
      const fboFrom = await engine.renderSceneToFbo(engine.fboFrom, fromEp, FIXED_TIME, FIXED_PLUGGED);
      engine.blitFboToScreen(fboFrom);
      const refFrom = engine.readCanvasPixels().data;

      // Render FBO_To and read reference blitted to screen
      const fboTo = await engine.renderSceneToFbo(engine.fboTo, toEp, FIXED_TIME, FIXED_PLUGGED);
      engine.blitFboToScreen(fboTo);
      const refTo = engine.readCanvasPixels().data;

      // Transition at p = 0.0
      await engine.renderTransitionFrame({
        fromEndpoint: fromEp,
        toEndpoint: toEp,
        transitionName: tc.mode,
        progress: 0.0,
        uTime: FIXED_TIME,
        uPlugged: FIXED_PLUGGED,
      });
      const bufP0 = engine.readCanvasPixels().data;

      // Transition at p = 1.0
      await engine.renderTransitionFrame({
        fromEndpoint: fromEp,
        toEndpoint: toEp,
        transitionName: tc.mode,
        progress: 1.0,
        uTime: FIXED_TIME,
        uPlugged: FIXED_PLUGGED,
      });
      const bufP1 = engine.readCanvasPixels().data;

      const mseP0 = computeSampledMse(bufP0, refFrom, pixelCount, 7);
      const mseP1 = computeSampledMse(bufP1, refTo, pixelCount, 7);
      if (mseP0 > maxMseP0) maxMseP0 = mseP0;
      if (mseP1 > maxMseP1) maxMseP1 = mseP1;

      const ok = mseP0 < 1e-4 && mseP1 < 1e-4;
      endpointMetrics[tc.mode] = { mse_p0: mseP0, mse_p1: mseP1, pass: ok };
      checks.push({
        id: `endpoints_${tc.mode}`,
        name: `endpoints ${tc.mode}`,
        pass: ok,
        mse_p0: mseP0,
        mse_p1: mseP1,
        detail: `mse_p0=${mseP0.toExponential(2)} · mse_p1=${mseP1.toExponential(2)}`,
      });
    } catch (err) {
      const msg = String(err && err.message ? err.message : err);
      maxMseP0 = 1;
      maxMseP1 = 1;
      checks.push({
        id: `endpoints_${tc.mode}`,
        name: `endpoints ${tc.mode}`,
        pass: false,
        detail: msg.slice(0, 120),
      });
    }
  }

  // 3. Dedicated osc_line continuity test (gallery:twilight -> telemetry:night)
  let oscEndpointMaxDiff = 1.0;
  let oscSettleRmse = 1.0;
  try {
    const fromOsc = engine.resolveEndpoint({
      pack: 'gallery',
      variant: 'twilight',
      artwork: 'original_twilight_street',
    });
    const toOsc = engine.resolveEndpoint({
      pack: 'telemetry',
      variant: 'night',
      artwork: '',
    });

    // Direct render of telemetry:night to screen
    await engine.renderSceneDirectToScreen(toOsc, FIXED_TIME, FIXED_PLUGGED);
    const directTelemetry = engine.readCanvasPixels().data;

    // osc_line at p = 1.0
    await engine.renderTransitionFrame({
      fromEndpoint: fromOsc,
      toEndpoint: toOsc,
      transitionName: 'osc_line',
      progress: 1.0,
      uTime: FIXED_TIME,
      uPlugged: FIXED_PLUGGED,
    });
    const oscP1 = engine.readCanvasPixels().data;

    // osc_line at p = 0.96
    await engine.renderTransitionFrame({
      fromEndpoint: fromOsc,
      toEndpoint: toOsc,
      transitionName: 'osc_line',
      progress: 0.96,
      uTime: FIXED_TIME,
      uPlugged: FIXED_PLUGGED,
    });
    const oscP96 = engine.readCanvasPixels().data;

    const endMetrics = computeFullDiffMetrics(oscP1, directTelemetry, pixelCount);
    const settleMetrics = computeFullDiffMetrics(oscP96, oscP1, pixelCount);

    oscEndpointMaxDiff = endMetrics.maxDiff;
    oscSettleRmse = settleMetrics.rmse;

    const endOk = oscEndpointMaxDiff <= 1.0 / 255.0 + 1e-4;
    const settleOk = oscSettleRmse < 0.025;

    checks.push({
      id: 'osc_line_endpoint_exact',
      name: 'osc_line p=1.0 vs direct telemetry:night',
      pass: endOk,
      osc_endpoint_max_diff: oscEndpointMaxDiff,
      max_diff_byte: endMetrics.maxDiffByte,
      detail: `max_diff=${oscEndpointMaxDiff.toFixed(6)} (${endMetrics.maxDiffByte}/255)`,
    });

    checks.push({
      id: 'osc_line_settle_smooth',
      name: 'osc_line settle RMSE (p=0.96 -> p=1.0)',
      pass: settleOk,
      osc_settle_rmse: oscSettleRmse,
      detail: `rmse=${oscSettleRmse.toFixed(5)} (< 0.025)`,
    });
  } catch (err) {
    const msg = String(err && err.message ? err.message : err);
    checks.push({
      id: 'osc_line_continuity',
      name: 'osc_line continuity',
      pass: false,
      detail: msg.slice(0, 120),
    });
  }

  // 4. Dedicated pixel_rooftop GL_NEAREST 4x4 block integrity & palette richness
  let pixelIntraBlockMaxDiff = 255;
  let pixelUniqueColors = 0;
  try {
    const pixelEp = engine.resolveEndpoint({
      pack: 'pixel',
      variant: 'dusk',
      artwork: '',
    });

    await engine.renderSceneDirectToScreen(pixelEp, FIXED_TIME, FIXED_PLUGGED);
    const pixBuf = engine.readCanvasPixels().data;
    const pixStats = inspectPixelNearestBlocks(
      pixBuf,
      SELFTEST_W,
      SELFTEST_H,
      pixelEp.logicalSize[0],
      pixelEp.logicalSize[1]
    );

    pixelIntraBlockMaxDiff = pixStats.intraBlockMaxDiff;
    pixelUniqueColors = pixStats.uniqueColors;

    const nearestOk = pixelIntraBlockMaxDiff === 0;
    const paletteOk = pixelUniqueColors >= 8;

    checks.push({
      id: 'pixel_nearest_blocks',
      name: 'pixel_rooftop 200 aligned 4×4 GL_NEAREST blocks',
      pass: nearestOk,
      pixel_intra_block_max_diff: pixelIntraBlockMaxDiff,
      blocks_checked: pixStats.blocksChecked,
      detail: `intra_block_max_diff=${pixelIntraBlockMaxDiff} (${pixStats.blocksChecked} blocks, ${pixStats.scaleX}×${pixStats.scaleY})`,
    });

    checks.push({
      id: 'pixel_palette_colors',
      name: 'pixel_rooftop distinct palette colors',
      pass: paletteOk,
      pixel_unique_colors: pixelUniqueColors,
      detail: `unique_colors=${pixelUniqueColors} (>= 8)`,
    });
  } catch (err) {
    const msg = String(err && err.message ? err.message : err);
    checks.push({
      id: 'pixel_rooftop_check',
      name: 'pixel_rooftop GL_NEAREST check',
      pass: false,
      detail: msg.slice(0, 120),
    });
  }

  const passedChecks = checks.filter((c) => c.pass).length;
  const failedChecks = checks.length - passedChecks;
  const pass = failedChecks === 0 && compileErrors.length === 0;
  const durationMs = Math.round(performance.now() - tStart);

  const result = {
    done: true,
    pass,
    durationMs,
    resolution: [SELFTEST_W, SELFTEST_H],
    uTime: FIXED_TIME,
    osc_endpoint_max_diff: oscEndpointMaxDiff,
    osc_settle_rmse: oscSettleRmse,
    pixel_intra_block_max_diff: pixelIntraBlockMaxDiff,
    pixel_unique_colors: pixelUniqueColors,
    summary: {
      totalChecks: checks.length,
      passedChecks,
      failedChecks,
      shadersCompiled,
      shadersExpected,
      compileErrorCount: compileErrors.length,
      compileErrors,
      max_mse_p0: maxMseP0,
      max_mse_p1: maxMseP1,
      osc_endpoint_max_diff: oscEndpointMaxDiff,
      osc_settle_rmse: oscSettleRmse,
      pixel_intra_block_max_diff: pixelIntraBlockMaxDiff,
      pixel_unique_colors: pixelUniqueColors,
      endpointMetrics,
    },
    checks,
  };

  window.__selftest = result;
  renderReportOverlay(result);
  return result;
}
