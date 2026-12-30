// Y700 Live Theme · WebGL2 Interactive Transition Studio
// Single-source GLSL #version 300 es pipeline matching Android OpenGL ES 3.0 conventions.

const FULLSCREEN_VERT_SRC = `#version 300 es
precision highp float;
out vec2 vUv;
void main() {
  vec2 pos = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);
  vUv = pos * 0.5 + 0.5;
  gl_Position = vec4(pos, 0.0, 1.0);
}
`;

const BLIT_FRAG_SRC = `#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uTex;
void main() {
  fragColor = texture(uTex, vUv);
}
`;

export const BUILTIN_SCENES = [
  'gallery',
  'telemetry',
  'riso',
  'tactical',
  'pixel_rooftop',
];

export const BUILTIN_TRANSITION_FILES = [
  'osc_line',
  'riso_register',
  'radar_sweep',
  'pixel_collapse',
  'shadow_hour',
  'light_ripple',
  'crossfade',
];

export const BUILTIN_TRANSITION_MODES = [
  'osc_line',
  'riso_register',
  'radar_sweep',
  'pixel_collapse',
  'pixel_collapse:reverse',
  'shadow_hour',
  'light_ripple',
  'crossfade',
];

export const DEMOS = {
  osc_line: {
    id: 'osc_line',
    label: '一线成谱',
    from: { pack: 'gallery', variant: 'twilight', artwork: 'original_twilight_street' },
    to: { pack: 'telemetry', variant: 'night', artwork: '' },
    transition: 'osc_line',
    durationMs: 3400,
    staticTimeText: '18:00',
  },
  telemetry_settled: {
    id: 'telemetry_settled',
    label: '暗夜遥测',
    from: { pack: 'gallery', variant: 'twilight', artwork: 'original_twilight_street' },
    to: { pack: 'telemetry', variant: 'night', artwork: '' },
    transition: 'osc_line',
    durationMs: 3400,
    settled: true,
    defaultProgress: 1.0,
    staticTimeText: '18:05',
  },
  riso_register: {
    id: 'riso_register',
    label: '分色套印',
    from: { pack: 'gallery', variant: 'twilight', artwork: 'cassette_sunset' },
    to: { pack: 'riso', variant: 'day', artwork: '' },
    transition: 'riso_register',
    durationMs: 2800,
    staticTimeText: '17:20',
  },
  radar_sweep: {
    id: 'radar_sweep',
    label: '雷达扇扫',
    from: { pack: 'gallery', variant: 'day', artwork: 'coastal_crossing' },
    to: { pack: 'tactical', variant: 'night', artwork: '' },
    transition: 'radar_sweep',
    durationMs: 2800,
    staticTimeText: '14:30',
  },
  pixel_collapse: {
    id: 'pixel_collapse',
    label: '像素坍缩',
    from: { pack: 'gallery', variant: 'twilight', artwork: 'golden_station' },
    to: { pack: 'pixel', variant: 'dusk', artwork: '' },
    transition: 'pixel_collapse',
    durationMs: 3000,
    staticTimeText: '17:45',
  },
  pixel_reverse: {
    id: 'pixel_reverse',
    label: '像素切出',
    from: { pack: 'pixel', variant: 'day', artwork: '' },
    to: { pack: 'gallery', variant: 'day', artwork: 'summer_meadow' },
    transition: 'pixel_collapse:reverse',
    durationMs: 3000,
    staticTimeText: '09:15',
  },
  shadow_hour: {
    id: 'shadow_hour',
    label: '影时间 00:00',
    from: { pack: 'pixel', variant: 'night', artwork: '' },
    to: { pack: 'pixel', variant: 'shadow', artwork: '' },
    transition: 'shadow_hour',
    durationMs: 4000,
    staticTimeText: '00:00',
  },
  light_ripple: {
    id: 'light_ripple',
    label: '光源波纹',
    from: { pack: 'gallery', variant: 'twilight', artwork: 'painted_sunset_sea' },
    to: { pack: 'gallery', variant: 'night', artwork: 'moon_glass' },
    transition: 'light_ripple',
    durationMs: 2600,
    staticTimeText: '19:40',
  },
};

export function hexToRgb(hex, fallback = [0.5, 0.5, 0.5]) {
  if (typeof hex !== 'string') return fallback;
  const clean = hex.trim().replace(/^#/, '');
  if (!/^[0-9a-fA-F]{6}$/.test(clean)) return fallback;
  const n = parseInt(clean, 16);
  return [((n >> 16) & 255) / 255, ((n >> 8) & 255) / 255, (n & 255) / 255];
}

export function deriveMonetPalette(monet, isDark) {
  const clean = ((monet && monet.seed) || '#E8A23A').replace('#', '');
  const num = parseInt(clean, 16) || 0;
  const r = ((num >> 16) & 255) / 255;
  const g = ((num >> 8) & 255) / 255;
  const b = (num & 255) / 255;
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const l = (max + min) / 2;
  let h = 0;
  let s = 0;
  if (max !== min) {
    const d = max - min;
    s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
    h =
      (max === r
        ? (g - b) / d + (g < b ? 6 : 0)
        : max === g
          ? (b - r) / d + 2
          : (r - g) / d + 4) * 60;
    s *= 100;
  }

  const style = (monet && monet.style) || 'TONAL_SPOT';
  const aMult = ((monet && monet.accent_saturation) ?? 100) / 100;
  const bMult = ((monet && monet.background_saturation) ?? 100) / 100;
  const preset =
    {
      CMF: [Math.max(s, 76), 5, 18],
      VIBRANT: [84, 22, 42],
      EXPRESSIVE: [72, 20, 115],
      FIDELITY: [Math.max(s, 45), 12, 35],
      FRUIT_SALAD: [78, 18, -50],
      SPRITZ: [14, 4, 0],
      TONAL_SPOT: [54, 14, 60],
    }[style] || [54, 14, 60];

  const accentS = Math.min(100, preset[0] * aMult);
  const neutralS = Math.min(65, preset[1] * bMult);
  const hslHex = (hue, sat, lig) => {
    hue = ((hue % 360) + 360) % 360;
    sat /= 100;
    lig /= 100;
    const k = (n) => (n + hue / 30) % 12;
    const a = sat * Math.min(lig, 1 - lig);
    const f = (n) =>
      Math.round((lig - a * Math.max(-1, Math.min(k(n) - 3, Math.min(9 - k(n), 1)))) * 255)
        .toString(16)
        .padStart(2, '0');
    return ('#' + f(0) + f(8) + f(4)).toUpperCase();
  };

  return isDark
    ? {
        primary: hslHex(h, accentS, 72),
        onPrimary: hslHex(h, Math.min(85, accentS), 16),
        iconBg: hslHex(h, Math.min(48, neutralS * 1.45 + 6), 20),
        iconStroke: hslHex(h, accentS, 78),
        surfaceContainer: hslHex(h, neutralS, 14),
        onSurface: hslHex(h, Math.min(20, neutralS), 91),
        tertiary: hslHex(h + preset[2], Math.min(90, accentS * 0.9), 74),
      }
    : {
        primary: hslHex(h, accentS, 38),
        onPrimary: '#FFFFFF',
        iconBg: hslHex(h, Math.min(65, neutralS * 1.6 + 14), 88),
        iconStroke: hslHex(h, accentS, 28),
        surfaceContainer: hslHex(h, neutralS, 93),
        onSurface: hslHex(h, Math.min(24, neutralS), 14),
        tertiary: hslHex(h + preset[2], Math.min(85, accentS * 0.85), 36),
      };
}

export function focusJsonToGl(focus) {
  const fx = Array.isArray(focus) && Number.isFinite(Number(focus[0])) ? Number(focus[0]) : 0.5;
  const fy = Array.isArray(focus) && Number.isFinite(Number(focus[1])) ? Number(focus[1]) : 0.5;
  return [fx, 1.0 - fy];
}

export function oscJsonToGl(osc) {
  if (!osc || typeof osc !== 'object') {
    return {
      cfg: [0.36, 0.028, 3.0, 0.24],
      widthPx: 1.6,
    };
  }
  const yTop = Number.isFinite(Number(osc.y)) ? Number(osc.y) : 0.64;
  const amp = Number.isFinite(Number(osc.amp)) ? Number(osc.amp) : 0.028;
  const freq = Number.isFinite(Number(osc.freq)) ? Number(osc.freq) : 3.0;
  const speed = Number.isFinite(Number(osc.speed)) ? Number(osc.speed) : 0.24;
  const widthPx = Number.isFinite(Number(osc.width_px)) ? Number(osc.width_px) : 1.6;
  return {
    cfg: [1.0 - yTop, amp, freq, speed],
    widthPx,
  };
}

function defaultGrade(raw) {
  const g = raw && typeof raw === 'object' ? raw : {};
  return {
    saturation: Number.isFinite(Number(g.saturation)) ? Number(g.saturation) : 1.0,
    exposure: Number.isFinite(Number(g.exposure)) ? Number(g.exposure) : 0.0,
    temperature: Number.isFinite(Number(g.temperature)) ? Number(g.temperature) : 0.0,
    contrast: Number.isFinite(Number(g.contrast)) ? Number(g.contrast) : 1.0,
    vignette: Number.isFinite(Number(g.vignette)) ? Number(g.vignette) : 0.0,
  };
}

function resolveIncludePath(currentPath, includeTarget) {
  if (includeTarget.startsWith('/')) {
    return includeTarget.replace(/^\/+/, '');
  }
  if (includeTarget.startsWith('lib/') || includeTarget.startsWith('scenes/') || includeTarget.startsWith('transitions/')) {
    return includeTarget;
  }
  const slashIdx = currentPath.lastIndexOf('/');
  const baseDir = slashIdx >= 0 ? currentPath.slice(0, slashIdx + 1) : '';
  return baseDir + includeTarget;
}

export class Y700Engine {
  constructor(canvas) {
    this.canvas = canvas;
    const gl = canvas.getContext('webgl2', {
      alpha: false,
      antialias: false,
      depth: false,
      stencil: false,
      preserveDrawingBuffer: true,
      powerPreference: 'high-performance',
    });
    if (!gl) {
      throw new Error('WebGL2 context unavailable on this browser/GPU.');
    }
    this.gl = gl;
    // Strict Y-orientation invariant matching Android GLUtils.texImage2D
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);

    this.vao = gl.createVertexArray();
    gl.bindVertexArray(this.vao);

    this.sourceCache = new Map();
    this.programCache = new Map();
    this.programPromiseCache = new Map();
    this.uniformCache = new Map();
    this.textureCache = new Map();

    this.packs = [];
    this.packMap = new Map();
    this.profiles = [];

    this.fboFrom = { fb: null, tex: null, width: 0, height: 0, filter: 0 };
    this.fboTo = { fb: null, tex: null, width: 0, height: 0, filter: 0 };

    // 1x1 dark fallback texture for scenes without artwork bound
    this.dummyTex = this._createSolidTexture(0, 0, 0, 255);
    this.blitProgram = this._compileRawProgram('__blit__', BLIT_FRAG_SRC);
  }

  _createSolidTexture(r, g, b, a) {
    const gl = this.gl;
    const tex = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.texImage2D(
      gl.TEXTURE_2D,
      0,
      gl.RGBA,
      1,
      1,
      0,
      gl.RGBA,
      gl.UNSIGNED_BYTE,
      new Uint8Array([r, g, b, a])
    );
    gl.bindTexture(gl.TEXTURE_2D, null);
    return tex;
  }

  async loadPacksIndex() {
    const res = await fetch('/packs/index.json', { cache: 'no-store' });
    if (!res.ok) {
      throw new Error(`Failed to fetch /packs/index.json (HTTP ${res.status})`);
    }
    const data = await res.json();
    const rawPacks = Array.isArray(data.packs) ? data.packs : [];
    this.packs = rawPacks.map((entry) => {
      const packObj = entry.pack && typeof entry.pack === 'object' ? entry.pack : entry;
      return {
        id: entry.id || packObj.id,
        name: entry.name || packObj.name || entry.id,
        order: Number.isFinite(Number(entry.order)) ? Number(entry.order) : Number(packObj.order || 99),
        source: entry.source || 'packs',
        pack: packObj,
      };
    });
    this.packs.sort((a, b) => a.order - b.order);
    this.packMap.clear();
    for (const p of this.packs) {
      this.packMap.set(p.id, p);
    }
    this.profiles = Array.isArray(data.profiles) ? data.profiles : [];
    return data;
  }

  setCanvasResolution(width, height) {
    if (this.canvas.width !== width || this.canvas.height !== height) {
      this.canvas.width = width;
      this.canvas.height = height;
    }
  }

  async fetchShaderSource(relPath, customUrl = null) {
    const cacheKey = customUrl || `/shaders/${relPath}`;
    if (this.sourceCache.has(cacheKey)) {
      return this.sourceCache.get(cacheKey);
    }
    const res = await fetch(cacheKey, { cache: 'no-store' });
    if (!res.ok) {
      throw new Error(`Failed to fetch shader ${cacheKey} (HTTP ${res.status})`);
    }
    const text = await res.text();
    this.sourceCache.set(cacheKey, text);
    return text;
  }

  async preprocessShader(relPath, customUrl = null) {
    const included = new Set();
    const stack = [];

    const expand = async (path, urlOverride, isRoot) => {
      if (stack.includes(path)) {
        throw new Error(`Circular #include detected: ${[...stack, path].join(' -> ')}`);
      }
      if (!isRoot && included.has(path)) {
        return `// [dedup include skipped: ${path}]\n`;
      }
      included.add(path);
      stack.push(path);

      const raw = await this.fetchShaderSource(path, urlOverride);
      const lines = raw.replace(/\r\n/g, '\n').split('\n');
      const out = [];

      for (let i = 0; i < lines.length; i++) {
        const line = lines[i];
        if (!isRoot && /^\s*#version\b/.test(line)) {
          continue;
        }
        const m = line.match(/^\s*#include\s+"([^"]+)"\s*$/);
        if (m) {
          const targetRel = resolveIncludePath(path, m[1]);
          const child = await expand(targetRel, null, false);
          out.push(`// --- begin include ${targetRel} ---`);
          out.push(child);
          out.push(`// --- end include ${targetRel} ---`);
        } else {
          out.push(line);
        }
      }

      stack.pop();
      return out.join('\n');
    };

    return expand(relPath, customUrl, true);
  }

  _compileRawProgram(cacheKey, fragSrc) {
    const gl = this.gl;
    const vs = gl.createShader(gl.VERTEX_SHADER);
    gl.shaderSource(vs, FULLSCREEN_VERT_SRC);
    gl.compileShader(vs);
    if (!gl.getShaderParameter(vs, gl.COMPILE_STATUS)) {
      const log = gl.getShaderInfoLog(vs);
      gl.deleteShader(vs);
      throw new Error(`Vertex shader compile error (${cacheKey}): ${log}`);
    }

    const fs = gl.createShader(gl.FRAGMENT_SHADER);
    gl.shaderSource(fs, fragSrc);
    gl.compileShader(fs);
    if (!gl.getShaderParameter(fs, gl.COMPILE_STATUS)) {
      const log = gl.getShaderInfoLog(fs);
      gl.deleteShader(vs);
      gl.deleteShader(fs);
      throw new Error(`Fragment shader compile error (${cacheKey}):\n${log}`);
    }

    const prog = gl.createProgram();
    gl.attachShader(prog, vs);
    gl.attachShader(prog, fs);
    gl.linkProgram(prog);
    gl.deleteShader(vs);
    gl.deleteShader(fs);

    if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) {
      const log = gl.getProgramInfoLog(prog);
      gl.deleteProgram(prog);
      throw new Error(`Program link error (${cacheKey}):\n${log}`);
    }

    this.programCache.set(cacheKey, prog);
    this.uniformCache.set(prog, new Map());
    return prog;
  }

  async ensureSceneProgram(sceneName, packId = null) {
    let relPath;
    let customUrl = null;
    if (sceneName.startsWith('pack:')) {
      const rest = sceneName.slice(5);
      const parts = rest.split('/');
      const pid = parts.length > 1 ? parts[0] : packId;
      const fname = parts.length > 1 ? parts.slice(1).join('/') : parts[0];
      relPath = `pack:${pid}/${fname}.frag`;
      customUrl = `/packs/${pid}/shaders/${fname}.frag`;
    } else {
      relPath = `scenes/${sceneName}.frag`;
    }

    const cacheKey = `scene:${relPath}`;
    if (this.programCache.has(cacheKey)) {
      return this.programCache.get(cacheKey);
    }
    if (this.programPromiseCache.has(cacheKey)) {
      return this.programPromiseCache.get(cacheKey);
    }
    const promise = (async () => {
      try {
        const expanded = await this.preprocessShader(relPath, customUrl);
        return this._compileRawProgram(cacheKey, expanded);
      } finally {
        this.programPromiseCache.delete(cacheKey);
      }
    })();
    this.programPromiseCache.set(cacheKey, promise);
    return promise;
  }

  async ensureTransitionProgram(transitionName) {
    const baseName = transitionName.split(':')[0];
    const relPath = `transitions/${baseName}.frag`;
    const cacheKey = `transition:${relPath}`;
    if (this.programCache.has(cacheKey)) {
      return this.programCache.get(cacheKey);
    }
    if (this.programPromiseCache.has(cacheKey)) {
      return this.programPromiseCache.get(cacheKey);
    }
    const promise = (async () => {
      try {
        const expanded = await this.preprocessShader(relPath, null);
        return this._compileRawProgram(cacheKey, expanded);
      } finally {
        this.programPromiseCache.delete(cacheKey);
      }
    })();
    this.programPromiseCache.set(cacheKey, promise);
    return promise;
  }

  _getLoc(prog, name) {
    let map = this.uniformCache.get(prog);
    if (!map) {
      map = new Map();
      this.uniformCache.set(prog, map);
    }
    if (map.has(name)) return map.get(name);
    let loc = this.gl.getUniformLocation(prog, name);
    if (loc === null && !name.includes('[')) {
      loc = this.gl.getUniformLocation(prog, `${name}[0]`);
    }
    map.set(name, loc);
    return loc;
  }

  _set1f(prog, name, v) {
    const loc = this._getLoc(prog, name);
    if (loc !== null) this.gl.uniform1f(loc, v);
  }

  _set1i(prog, name, v) {
    const loc = this._getLoc(prog, name);
    if (loc !== null) this.gl.uniform1i(loc, v);
  }

  _set2f(prog, name, x, y) {
    const loc = this._getLoc(prog, name);
    if (loc !== null) this.gl.uniform2f(loc, x, y);
  }

  _set3fv(prog, name, arr) {
    const loc = this._getLoc(prog, name);
    if (loc !== null) this.gl.uniform3fv(loc, arr);
  }

  _set4f(prog, name, x, y, z, w) {
    const loc = this._getLoc(prog, name);
    if (loc !== null) this.gl.uniform4f(loc, x, y, z, w);
  }

  _set4fv(prog, name, arr) {
    const loc = this._getLoc(prog, name);
    if (loc !== null) this.gl.uniform4fv(loc, arr);
  }

  ensureArtworkTexture(url) {
    if (!url) return Promise.resolve(null);
    if (this.textureCache.has(url)) {
      return this.textureCache.get(url).promise;
    }

    const entry = {
      url,
      tex: null,
      width: 0,
      height: 0,
      ready: false,
      failed: false,
      promise: null,
    };

    entry.promise = new Promise((resolve) => {
      const img = new Image();
      img.crossOrigin = 'anonymous';
      img.onload = () => {
        const gl = this.gl;
        const tex = gl.createTexture();
        gl.bindTexture(gl.TEXTURE_2D, tex);
        // Critical invariant: NEVER enable UNPACK_FLIP_Y_WEBGL!
        gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
        gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, img);
        gl.generateMipmap(gl.TEXTURE_2D);
        gl.bindTexture(gl.TEXTURE_2D, null);

        entry.tex = tex;
        entry.width = img.naturalWidth || img.width;
        entry.height = img.naturalHeight || img.height;
        entry.ready = true;
        resolve(entry);
      };
      img.onerror = () => {
        entry.failed = true;
        resolve(null);
      };
      img.src = url;
    });

    this.textureCache.set(url, entry);
    return entry.promise;
  }

  getCachedArtwork(url) {
    if (!url) return null;
    const entry = this.textureCache.get(url);
    return entry && entry.ready ? entry : null;
  }

  resolveEndpoint(spec, overrides = null) {
    const packEntry = this.packMap.get(spec.pack) || this.packs[0];
    if (!packEntry) {
      throw new Error('No packs loaded from /packs/index.json');
    }
    const pack = packEntry.pack;
    const variantIds = Object.keys(pack.variants || {});
    const variantId = pack.variants[spec.variant] ? spec.variant : variantIds[0];
    const variant = pack.variants[variantId];
    const artworks = Array.isArray(variant.artworks) ? variant.artworks : [];

    let artwork = null;
    if (artworks.length > 0) {
      artwork = artworks.find((a) => a.id === spec.artwork) || artworks[0];
    }

    const baseFocus = artwork && Array.isArray(artwork.focus)
      ? artwork.focus
      : (Array.isArray(variant.focus) ? variant.focus : [0.5, 0.5]);
    const focus = overrides && Array.isArray(overrides.focus)
      ? [...overrides.focus]
      : [...baseFocus];

    const baseGrade = defaultGrade((artwork && artwork.grade) || variant.grade);
    const grade = overrides && overrides.grade
      ? { ...baseGrade, ...overrides.grade }
      : baseGrade;

    const params = variant.params || {};
    const colors = (artwork && artwork.colors) || variant.colors || {};
    const rawMonet = (artwork && artwork.monet) || variant.monet || {};
    const monet = {
      seed: rawMonet.seed || colors.primary || '#E8A23A',
      style: rawMonet.style || 'TONAL_SPOT',
      accent_saturation: Number.isFinite(Number(rawMonet.accent_saturation)) ? Number(rawMonet.accent_saturation) : 110,
      background_saturation: Number.isFinite(Number(rawMonet.background_saturation)) ? Number(rawMonet.background_saturation) : 90,
      background_lightness: Number.isFinite(Number(rawMonet.background_lightness)) ? Number(rawMonet.background_lightness) : 100,
    };
    const scene = variant.scene || 'gallery';
    const isNearest = scene === 'pixel_rooftop' || variant.sampling === 'nearest';
    const logicalSize = Array.isArray(variant.logical_size) && variant.logical_size.length === 2
      ? [Number(variant.logical_size[0]), Number(variant.logical_size[1])]
      : [380, 238];

    const extraRaw = Array.isArray(variant.extra) ? variant.extra : [0, 0, 0, 0];
    const extra = [
      Number(extraRaw[0] || 0),
      Number(extraRaw[1] || 0),
      Number(extraRaw[2] || 0),
      Number(extraRaw[3] || 0),
    ];

    let paletteFlat = null;
    if (Array.isArray(variant.palette) && variant.palette.length === 16) {
      paletteFlat = new Float32Array(48);
      for (let i = 0; i < 16; i++) {
        const rgb = hexToRgb(variant.palette[i], [0, 0, 0]);
        paletteFlat[i * 3] = rgb[0];
        paletteFlat[i * 3 + 1] = rgb[1];
        paletteFlat[i * 3 + 2] = rgb[2];
      }
    }

    const artUrl = artwork && artwork.file ? `/packs/${packEntry.id}/${artwork.file}` : null;

    return {
      packId: packEntry.id,
      packName: packEntry.name,
      source: packEntry.source,
      variantId,
      variantLabel: variant.label || variantId,
      artworkId: artwork ? artwork.id : '',
      artworkTitle: artwork ? artwork.title : '',
      artUrl,
      scene,
      sampling: isNearest ? 'nearest' : 'linear',
      isNearest,
      logicalSize,
      focus,
      focusGl: focusJsonToGl(focus),
      grade,
      params: {
        uBg: hexToRgb(params.uBg, hexToRgb(colors.primary, [0.08, 0.09, 0.11])),
        uInk: hexToRgb(params.uInk, hexToRgb(colors.secondary, [0.85, 0.83, 0.78])),
        uAccent: hexToRgb(params.uAccent, hexToRgb(colors.tertiary, [0.91, 0.64, 0.23])),
        uSub: hexToRgb(params.uSub, [0.16, 0.18, 0.21]),
      },
      colors,
      monet,
      osc: variant.osc || null,
      extra,
      paletteFlat,
      overlay: variant.overlay || null,
    };
  }

  _ensureFbo(slot, width, height, filter) {
    const gl = this.gl;
    if (slot.fb && slot.width === width && slot.height === height && slot.filter === filter) {
      return slot;
    }
    if (slot.tex) gl.deleteTexture(slot.tex);
    if (slot.fb) gl.deleteFramebuffer(slot.fb);

    const tex = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, filter);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, filter);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, width, height, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);

    const fb = gl.createFramebuffer();
    gl.bindFramebuffer(gl.FRAMEBUFFER, fb);
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tex, 0);

    const status = gl.checkFramebufferStatus(gl.FRAMEBUFFER);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.bindTexture(gl.TEXTURE_2D, null);

    if (status !== gl.FRAMEBUFFER_COMPLETE) {
      throw new Error(`FBO incomplete (${width}x${height}): 0x${status.toString(16)}`);
    }

    slot.fb = fb;
    slot.tex = tex;
    slot.width = width;
    slot.height = height;
    slot.filter = filter;
    return slot;
  }

  _bindAndDrawScene(prog, endpoint, targetW, targetH, uTime, uPlugged) {
    const gl = this.gl;
    gl.useProgram(prog);
    gl.bindVertexArray(this.vao);

    this._set2f(prog, 'uResolution', targetW, targetH);
    this._set1f(prog, 'uTime', uTime);
    this._set1f(prog, 'uPlugged', uPlugged);
    this._set2f(prog, 'uFocus', endpoint.focusGl[0], endpoint.focusGl[1]);

    this._set3fv(prog, 'uColorBg', endpoint.params.uBg);
    this._set3fv(prog, 'uColorInk', endpoint.params.uInk);
    this._set3fv(prog, 'uColorAccent', endpoint.params.uAccent);
    this._set3fv(prog, 'uColorSub', endpoint.params.uSub);

    const g = endpoint.grade;
    this._set4f(prog, 'uGrade', g.saturation, g.exposure, g.temperature, g.contrast);
    this._set1f(prog, 'uVignette', g.vignette);

    const oscInfo = oscJsonToGl(endpoint.osc);
    this._set4f(prog, 'uOscCfg', oscInfo.cfg[0], oscInfo.cfg[1], oscInfo.cfg[2], oscInfo.cfg[3]);
    this._set1f(prog, 'uOscWidthPx', oscInfo.widthPx);

    this._set4f(prog, 'uSceneExtra', endpoint.extra[0], endpoint.extra[1], endpoint.extra[2], endpoint.extra[3]);

    if (endpoint.paletteFlat) {
      const palLoc = this._getLoc(prog, 'uPalette');
      if (palLoc !== null) {
        gl.uniform3fv(palLoc, endpoint.paletteFlat);
      }
    }

    const artEntry = this.getCachedArtwork(endpoint.artUrl);
    gl.activeTexture(gl.TEXTURE0);
    if (artEntry && artEntry.tex) {
      gl.bindTexture(gl.TEXTURE_2D, artEntry.tex);
      this._set1i(prog, 'uArtTex', 0);
      this._set1f(prog, 'uHasArt', 1.0);
      this._set2f(prog, 'uArtSize', artEntry.width, artEntry.height);
    } else {
      gl.bindTexture(gl.TEXTURE_2D, this.dummyTex);
      this._set1i(prog, 'uArtTex', 0);
      this._set1f(prog, 'uHasArt', 0.0);
      this._set2f(prog, 'uArtSize', 1.0, 1.0);
    }

    gl.drawArrays(gl.TRIANGLES, 0, 3);
  }

  async renderSceneToFbo(slot, endpoint, uTime, uPlugged) {
    const gl = this.gl;
    const prog = await this.ensureSceneProgram(endpoint.scene, endpoint.packId);
    const w = endpoint.isNearest ? endpoint.logicalSize[0] : this.canvas.width;
    const h = endpoint.isNearest ? endpoint.logicalSize[1] : this.canvas.height;
    const filter = endpoint.isNearest ? gl.NEAREST : gl.LINEAR;
    const fbo = this._ensureFbo(slot, w, h, filter);

    gl.bindFramebuffer(gl.FRAMEBUFFER, fbo.fb);
    gl.viewport(0, 0, w, h);
    this._bindAndDrawScene(prog, endpoint, w, h, uTime, uPlugged);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    return fbo;
  }

  async renderSceneDirectToScreen(endpoint, uTime, uPlugged) {
    const gl = this.gl;
    if (endpoint.isNearest) {
      const fbo = await this.renderSceneToFbo(this.fboTo, endpoint, uTime, uPlugged);
      this.blitFboToScreen(fbo);
      return;
    }
    const prog = await this.ensureSceneProgram(endpoint.scene, endpoint.packId);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.viewport(0, 0, this.canvas.width, this.canvas.height);
    this._bindAndDrawScene(prog, endpoint, this.canvas.width, this.canvas.height, uTime, uPlugged);
  }

  blitFboToScreen(fbo) {
    const gl = this.gl;
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.viewport(0, 0, this.canvas.width, this.canvas.height);
    gl.useProgram(this.blitProgram);
    gl.bindVertexArray(this.vao);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, fbo.tex);
    this._set1i(this.blitProgram, 'uTex', 0);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
  }

  async renderTransitionFrame({ fromEndpoint, toEndpoint, transitionName, progress, uTime, uPlugged }) {
    const gl = this.gl;
    const [, , transProg] = await Promise.all([
      this.ensureSceneProgram(fromEndpoint.scene, fromEndpoint.packId),
      this.ensureSceneProgram(toEndpoint.scene, toEndpoint.packId),
      this.ensureTransitionProgram(transitionName),
    ]);
    const fboFrom = await this.renderSceneToFbo(this.fboFrom, fromEndpoint, uTime, uPlugged);
    const fboTo = await this.renderSceneToFbo(this.fboTo, toEndpoint, uTime, uPlugged);

    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.viewport(0, 0, this.canvas.width, this.canvas.height);
    gl.useProgram(transProg);
    gl.bindVertexArray(this.vao);

    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, fboFrom.tex);
    this._set1i(transProg, 'uFrom', 0);

    gl.activeTexture(gl.TEXTURE1);
    gl.bindTexture(gl.TEXTURE_2D, fboTo.tex);
    this._set1i(transProg, 'uTo', 1);

    this._set1f(transProg, 'uProgress', progress);
    this._set1f(transProg, 'uTime', uTime);
    this._set1f(transProg, 'uPlugged', uPlugged);
    this._set2f(transProg, 'uResolution', this.canvas.width, this.canvas.height);

    this._set2f(transProg, 'uFocusFrom', fromEndpoint.focusGl[0], fromEndpoint.focusGl[1]);
    this._set2f(transProg, 'uFocusTo', toEndpoint.focusGl[0], toEndpoint.focusGl[1]);

    // OSC config: prefer To's osc, else From's osc, else default [0.36, 0.028, 3.0, 0.24]
    const activeOsc = toEndpoint.osc || fromEndpoint.osc || null;
    const oscInfo = oscJsonToGl(activeOsc);
    this._set4f(transProg, 'uOscCfg', oscInfo.cfg[0], oscInfo.cfg[1], oscInfo.cfg[2], oscInfo.cfg[3]);
    this._set1f(transProg, 'uOscWidthPx', oscInfo.widthPx);

    this._set3fv(transProg, 'uAccentTo', toEndpoint.params.uAccent);
    this._set3fv(transProg, 'uBgTo', toEndpoint.params.uBg);
    this._set3fv(transProg, 'uInkTo', toEndpoint.params.uInk);
    this._set3fv(transProg, 'uSubTo', toEndpoint.params.uSub);

    const logSize = toEndpoint.isNearest
      ? toEndpoint.logicalSize
      : (fromEndpoint.isNearest ? fromEndpoint.logicalSize : [380, 238]);
    this._set2f(transProg, 'uLogicalSize', logSize[0], logSize[1]);

    const isReverse = transitionName.includes(':reverse');
    const paramsArr = new Float32Array([
      isReverse ? 1.0 : 0.0, 1.0, 0.0, 0.0,
      0.0, 0.0, 0.0, 0.0,
    ]);
    this._set4fv(transProg, 'uParams', paramsArr);

    gl.drawArrays(gl.TRIANGLES, 0, 3);
    return { fboFrom, fboTo };
  }

  readCanvasPixels() {
    const gl = this.gl;
    const w = this.canvas.width;
    const h = this.canvas.height;
    const buf = new Uint8Array(w * h * 4);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.readPixels(0, 0, w, h, gl.RGBA, gl.UNSIGNED_BYTE, buf);
    return { width: w, height: h, data: buf };
  }
}

// -----------------------------------------------------------------------------
// Studio Controller & UI Binding
// -----------------------------------------------------------------------------

const canvas = document.getElementById('gl-canvas');
const canvasWrap = document.getElementById('canvas-wrap');

const dom = {
  drawer: document.getElementById('control-drawer'),
  reopenBtn: document.getElementById('drawer-reopen-btn'),
  btnHideDrawer: document.getElementById('btn-hide-drawer'),
  statusDot: document.getElementById('status-dot'),
  telemetryReadout: document.getElementById('telemetry-readout'),
  demoGrid: document.getElementById('demo-grid'),
  selTransition: document.getElementById('sel-transition'),
  rngProgress: document.getElementById('rng-progress'),
  progressValue: document.getElementById('progress-value'),
  btnPlay: document.getElementById('btn-play'),
  btnReplay: document.getElementById('btn-replay'),
  btnSwap: document.getElementById('btn-swap'),
  chkLoop: document.getElementById('chk-loop'),
  speedGroup: document.getElementById('speed-group'),
  inpDuration: document.getElementById('inp-duration'),
  packsCountBadge: document.getElementById('packs-count-badge'),
  selFromPack: document.getElementById('sel-from-pack'),
  selFromVariant: document.getElementById('sel-from-variant'),
  selFromArt: document.getElementById('sel-from-art'),
  fromSamplingTag: document.getElementById('from-sampling-tag'),
  selToPack: document.getElementById('sel-to-pack'),
  selToVariant: document.getElementById('sel-to-variant'),
  selToArt: document.getElementById('sel-to-art'),
  toSamplingTag: document.getElementById('to-sampling-tag'),
  gradeTargetGroup: document.getElementById('grade-target-group'),
  rngSat: document.getElementById('rng-sat'),
  rngExp: document.getElementById('rng-exp'),
  rngTemp: document.getElementById('rng-temp'),
  rngCont: document.getElementById('rng-cont'),
  rngVig: document.getElementById('rng-vig'),
  valSat: document.getElementById('val-sat'),
  valExp: document.getElementById('val-exp'),
  valTemp: document.getElementById('val-temp'),
  valCont: document.getElementById('val-cont'),
  valVig: document.getElementById('val-vig'),
  valFocus: document.getElementById('val-focus'),
  btnPickFocus: document.getElementById('btn-pick-focus'),
  btnResetGrade: document.getElementById('btn-reset-grade'),
  btnCopyJson: document.getElementById('btn-copy-json'),
  powerGroup: document.getElementById('power-group'),
  resGroup: document.getElementById('res-group'),
  chkHud: document.getElementById('chk-hud'),
  selHudAnchor: document.getElementById('sel-hud-anchor'),
  chkLauncherSim: document.getElementById('chk-launcher-sim'),
  launcherSimOverlay: document.getElementById('launcher-sim-overlay'),
  simMonetBadge: document.getElementById('sim-monet-badge'),
  monetSummaryVal: document.getElementById('monet-summary-val'),
  btnRunSelftest: document.getElementById('btn-run-selftest'),
  hudOverlay: document.getElementById('hud-overlay'),
  hudTime: document.getElementById('hud-time'),
  hudDate: document.getElementById('hud-date'),
  hudSep: document.querySelector('#hud-overlay .hud-sep'),
  hudTag: document.getElementById('hud-tag'),
  hudBatteryText: document.getElementById('hud-battery-text'),
  focusReticle: document.getElementById('focus-reticle'),
  focusReticleLabel: document.getElementById('focus-reticle-label'),
  toast: document.getElementById('toast'),
};

const state = {
  from: { pack: 'gallery', variant: 'twilight', artwork: 'original_twilight_street' },
  to: { pack: 'telemetry', variant: 'night', artwork: '' },
  overrides: {
    from: { grade: null, focus: null },
    to: { grade: null, focus: null },
  },
  gradeTarget: 'to',
  transition: 'osc_line',
  progress: 0.0,
  durationMs: 3400,
  speed: 1.0,
  playing: false,
  loop: false,
  plugged: true,
  resMode: 'preview', // 'preview' (1520x952) | 'native' (3040x1904)
  hudEnabled: true,
  hudAnchor: 'bottom-left',
  launcherSimEnabled: false,
  pickingFocus: false,
  activeDemo: 'osc_line',
  frozenTime: null, // number when URL ?time=...&p=... freezes time
  staticTimeText: null,
  uTime: 12.5,
  rafId: null,
  lastFrameMs: 0,
  framesRendered: 0,
  fps: 0,
  fpsSampleCount: 0,
  fpsSampleStartMs: 0,
  renderBusy: false,
  pendingRender: false,
  uiHidden: false,
  uiHardHidden: false,
};

let engine = null;
let toastTimer = null;

function showToast(msg) {
  dom.toast.textContent = msg;
  dom.toast.classList.remove('hidden');
  if (toastTimer) clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    dom.toast.classList.add('hidden');
  }, 2200);
}

function updateStatsWindow() {
  window.__engineStats = {
    fps: state.fps,
    framesRendered: state.framesRendered,
    rafActive: state.rafId !== null,
    plugged: state.plugged,
    progress: state.progress,
    resolution: [canvas.width, canvas.height],
  };
  const modeLabel = state.plugged ? `${state.fps} FPS` : '0 FPS (ECO)';
  dom.telemetryReadout.textContent = `${modeLabel} · ${state.framesRendered} F · ${canvas.width}×${canvas.height}`;
  dom.statusDot.classList.toggle('eco', !state.plugged);
}

function getCurrentEndpoints() {
  const fromEp = engine.resolveEndpoint(state.from, state.overrides.from);
  const toEp = engine.resolveEndpoint(state.to, state.overrides.to);
  return { fromEp, toEp };
}

function updateHudOverlay(fromEp, toEp) {
  const activeEp = state.progress >= 0.5 ? toEp : fromEp;
  const monet = activeEp.monet || { seed: (activeEp.colors && activeEp.colors.primary) || '#E8A23A', style: 'TONAL_SPOT' };
  const isDarkMonet = Boolean(activeEp.colors && activeEp.colors.dark_theme);
  const derived = deriveMonetPalette(monet, isDarkMonet);
  if (dom.monetSummaryVal) {
    dom.monetSummaryVal.textContent = `${monet.style} · ${monet.seed}`;
  }
  if (dom.launcherSimOverlay) {
    dom.launcherSimOverlay.classList.toggle('hidden', !state.launcherSimEnabled);
    dom.launcherSimOverlay.style.setProperty('--sim-icon-bg', derived.iconBg);
    dom.launcherSimOverlay.style.setProperty('--sim-icon-stroke', derived.iconStroke);
    dom.launcherSimOverlay.style.setProperty('--sim-surface', derived.surfaceContainer);
    dom.launcherSimOverlay.style.setProperty('--sim-on-surface', derived.onSurface);
    if (dom.simMonetBadge) {
      dom.simMonetBadge.textContent = `${monet.style} · ${monet.seed} (${isDarkMonet ? 'DARK' : 'LIGHT'})`;
    }
  }

  dom.hudOverlay.classList.toggle('hidden', !state.hudEnabled);
  if (!state.hudEnabled) return;

  dom.hudOverlay.classList.remove(
    'hud-anchor-bottom-left',
    'hud-anchor-top-left',
    'hud-anchor-top-right',
    'hud-anchor-bottom-right'
  );
  dom.hudOverlay.classList.add(`hud-anchor-${state.hudAnchor}`);

  const isDarkText = Boolean(activeEp.colors && activeEp.colors.dark_text);
  dom.hudOverlay.classList.toggle('hud-dark-text', isDarkText);

  const items = Array.isArray(activeEp.overlay && activeEp.overlay.items)
    ? activeEp.overlay.items
    : ['time', 'battery', 'tag'];
  const showDate = items.includes('date');
  dom.hudDate.classList.toggle('hidden', !showDate);
  if (dom.hudSep) {
    dom.hudSep.classList.toggle('hidden', !showDate);
  }

  if (state.staticTimeText) {
    dom.hudTime.textContent = state.staticTimeText;
    dom.hudDate.textContent = 'TUE · DEC 30';
  } else {
    const now = new Date();
    const hh = String(now.getHours()).padStart(2, '0');
    const mm = String(now.getMinutes()).padStart(2, '0');
    dom.hudTime.textContent = `${hh}:${mm}`;
    const days = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'];
    const months = ['JAN', 'FEB', 'MAR', 'APR', 'MAY', 'JUN', 'JUL', 'AUG', 'SEP', 'OCT', 'NOV', 'DEC'];
    dom.hudDate.textContent = `${days[now.getDay()]} · ${months[now.getMonth()]} ${String(now.getDate()).padStart(2, '0')}`;
  }

  dom.hudBatteryText.textContent = state.plugged ? 'CHG 86%' : 'BAT 86%';

  let tagText;
  if (!state.plugged && !state.playing) {
    tagText = `ECO // STATIC · 0FPS`;
  } else {
    const prefixMap = {
      telemetry: 'OSC',
      pixel: 'PIXEL',
      riso: 'RISO',
      tactical: 'TAC',
      gallery: 'GAL',
    };
    const prefix = prefixMap[activeEp.packId] || activeEp.packId.toUpperCase();
    const variantUpper = activeEp.variantId.toUpperCase();
    const fpsTag = state.plugged ? '60FPS' : 'SHORT';
    tagText = `${prefix} // ${variantUpper} · ${fpsTag}`;
  }
  dom.hudTag.textContent = tagText;
}

function updateFocusReticle(endpoint) {
  if (!state.pickingFocus) {
    dom.focusReticle.classList.add('hidden');
    return;
  }
  const [fx, fy] = endpoint.focus;
  dom.focusReticle.style.left = `${(fx * 100).toFixed(2)}%`;
  dom.focusReticle.style.top = `${(fy * 100).toFixed(2)}%`;
  dom.focusReticleLabel.textContent = `${fx.toFixed(2)}, ${fy.toFixed(2)}`;
  dom.focusReticle.classList.remove('hidden');
}

function syncGradeControls() {
  const { fromEp, toEp } = getCurrentEndpoints();
  const ep = state.gradeTarget === 'from' ? fromEp : toEp;
  const g = ep.grade;

  dom.rngSat.value = String(g.saturation);
  dom.rngExp.value = String(g.exposure);
  dom.rngTemp.value = String(g.temperature);
  dom.rngCont.value = String(g.contrast);
  dom.rngVig.value = String(g.vignette);

  dom.valSat.textContent = g.saturation.toFixed(2);
  dom.valExp.textContent = `${g.exposure >= 0 ? '+' : ''}${g.exposure.toFixed(2)}`;
  dom.valTemp.textContent = `${g.temperature >= 0 ? '+' : ''}${g.temperature.toFixed(2)}`;
  dom.valCont.textContent = g.contrast.toFixed(2);
  dom.valVig.textContent = g.vignette.toFixed(2);
  dom.valFocus.textContent = `[${ep.focus[0].toFixed(2)}, ${ep.focus[1].toFixed(2)}]`;
  updateFocusReticle(ep);
}

function populateEndpointSelectors(side) {
  const spec = state[side];
  const selPack = side === 'from' ? dom.selFromPack : dom.selToPack;
  const selVar = side === 'from' ? dom.selFromVariant : dom.selToVariant;
  const selArt = side === 'from' ? dom.selFromArt : dom.selToArt;
  const tagEl = side === 'from' ? dom.fromSamplingTag : dom.toSamplingTag;

  selPack.innerHTML = '';
  for (const p of engine.packs) {
    const opt = document.createElement('option');
    opt.value = p.id;
    opt.textContent = `${p.name} (${p.id})`;
    selPack.appendChild(opt);
  }
  if (!engine.packMap.has(spec.pack) && engine.packs.length > 0) {
    spec.pack = engine.packs[0].id;
  }
  selPack.value = spec.pack;

  const packEntry = engine.packMap.get(spec.pack);
  const variants = packEntry ? packEntry.pack.variants : {};
  const variantIds = Object.keys(variants);

  selVar.innerHTML = '';
  for (const vid of variantIds) {
    const v = variants[vid];
    const opt = document.createElement('option');
    opt.value = vid;
    opt.textContent = `${v.label || vid} (${vid})`;
    selVar.appendChild(opt);
  }
  if (!variants[spec.variant] && variantIds.length > 0) {
    spec.variant = variantIds[0];
  }
  selVar.value = spec.variant;

  const variant = variants[spec.variant] || {};
  const artworks = Array.isArray(variant.artworks) ? variant.artworks : [];
  selArt.innerHTML = '';
  if (artworks.length === 0) {
    const opt = document.createElement('option');
    opt.value = '';
    opt.textContent = '程序化渲染（无外挂画作）';
    selArt.appendChild(opt);
    selArt.disabled = true;
    spec.artwork = '';
  } else {
    selArt.disabled = false;
    for (const art of artworks) {
      const opt = document.createElement('option');
      opt.value = art.id;
      opt.textContent = `${art.title} (${art.id})`;
      selArt.appendChild(opt);
    }
    if (!artworks.some((a) => a.id === spec.artwork)) {
      spec.artwork = artworks[0].id;
    }
    selArt.value = spec.artwork;
  }

  const isNearest = variant.scene === 'pixel_rooftop' || variant.sampling === 'nearest';
  const lsize = Array.isArray(variant.logical_size) ? `${variant.logical_size[0]}×${variant.logical_size[1]}` : '380×238';
  tagEl.textContent = isNearest ? `NEAREST ${lsize}` : `LINEAR · ${packEntry ? packEntry.source : 'packs'}`;
  tagEl.classList.toggle('nearest', isNearest);
}

function syncUiControls() {
  dom.selTransition.value = state.transition;
  dom.rngProgress.value = String(state.progress);
  dom.progressValue.textContent = `p = ${state.progress.toFixed(3)}`;
  dom.btnPlay.textContent = state.playing ? '暂停' : '播放';
  dom.inpDuration.value = String(state.durationMs);
  dom.chkLoop.checked = state.loop;
  dom.chkHud.checked = state.hudEnabled;
  dom.selHudAnchor.value = state.hudAnchor;

  for (const btn of dom.demoGrid.querySelectorAll('.demo-btn')) {
    btn.classList.toggle('active', btn.dataset.demo === state.activeDemo);
  }
  for (const btn of dom.speedGroup.querySelectorAll('button')) {
    btn.classList.toggle('active', Number(btn.dataset.speed) === state.speed);
  }
  for (const btn of dom.powerGroup.querySelectorAll('button')) {
    btn.classList.toggle('active', (btn.dataset.plugged === '1') === state.plugged);
  }
  for (const btn of dom.resGroup.querySelectorAll('button')) {
    btn.classList.toggle('active', btn.dataset.res === state.resMode);
  }
  for (const btn of dom.gradeTargetGroup.querySelectorAll('button')) {
    btn.classList.toggle('active', btn.dataset.target === state.gradeTarget);
  }

  populateEndpointSelectors('from');
  populateEndpointSelectors('to');
  syncGradeControls();
  updateStatsWindow();
}

function shouldRunRafLoop() {
  // True 0 FPS ECO policy: when unplugged and not actively playing a transition, stop rAF completely!
  if (state.frozenTime !== null && !state.playing) return false;
  if (!state.plugged && !state.playing) return false;
  return true;
}

function stopRafLoop() {
  if (state.rafId !== null) {
    cancelAnimationFrame(state.rafId);
    state.rafId = null;
  }
  if (!state.plugged && !state.playing) {
    state.fps = 0;
    state.fpsSampleCount = 0;
  }
  updateStatsWindow();
}

function ensureRafLoop() {
  if (!shouldRunRafLoop()) {
    stopRafLoop();
    return;
  }
  if (state.rafId === null) {
    state.lastFrameMs = performance.now();
    state.fpsSampleStartMs = state.lastFrameMs;
    state.fpsSampleCount = 0;
    state.rafId = requestAnimationFrame(onAnimationFrame);
  }
}

async function preloadCurrentTextures() {
  const { fromEp, toEp } = getCurrentEndpoints();
  const tasks = [];
  if (fromEp.artUrl) tasks.push(engine.ensureArtworkTexture(fromEp.artUrl));
  if (toEp.artUrl) tasks.push(engine.ensureArtworkTexture(toEp.artUrl));
  if (tasks.length > 0) {
    await Promise.all(tasks);
  }
}

async function renderOnce(nowMs = performance.now()) {
  if (state.renderBusy) {
    state.pendingRender = true;
    return;
  }
  state.renderBusy = true;
  try {
    const { fromEp, toEp } = getCurrentEndpoints();
    // Dynamically keep crisp pixel presentation when pixel_rooftop is visible
    const pixelVisible = (fromEp.isNearest && state.progress < 0.999) || (toEp.isNearest && state.progress > 0.001);
    canvas.classList.toggle('pixel-crisp', pixelVisible);

    // Trigger lazy texture fetches if not yet loaded
    if (fromEp.artUrl && !engine.getCachedArtwork(fromEp.artUrl)) {
      engine.ensureArtworkTexture(fromEp.artUrl).then(() => requestSingleRender());
    }
    if (toEp.artUrl && !engine.getCachedArtwork(toEp.artUrl)) {
      engine.ensureArtworkTexture(toEp.artUrl).then(() => requestSingleRender());
    }

    const uTime = state.frozenTime !== null ? state.frozenTime : state.uTime;
    const uPlugged = state.plugged ? 1.0 : 0.0;

    await engine.renderTransitionFrame({
      fromEndpoint: fromEp,
      toEndpoint: toEp,
      transitionName: state.transition,
      progress: state.progress,
      uTime,
      uPlugged,
    });

    state.framesRendered += 1;
    if (shouldRunRafLoop()) {
      state.fpsSampleCount += 1;
      const elapsed = nowMs - state.fpsSampleStartMs;
      if (elapsed >= 400) {
        state.fps = Math.round((state.fpsSampleCount * 1000) / elapsed);
        state.fpsSampleCount = 0;
        state.fpsSampleStartMs = nowMs;
      }
    } else {
      state.fps = 0;
    }

    updateHudOverlay(fromEp, toEp);
    updateStatsWindow();
  } catch (err) {
    console.error('[Y700 Studio] Render error:', err);
    showToast(`渲染错误: ${err.message}`);
  } finally {
    state.renderBusy = false;
    if (state.pendingRender) {
      state.pendingRender = false;
      requestSingleRender();
    }
  }
}

function requestSingleRender() {
  if (state.rafId !== null) return;
  renderOnce(performance.now());
}

function onAnimationFrame(nowMs) {
  state.rafId = null;
  const dtSec = Math.min((nowMs - state.lastFrameMs) / 1000, 0.1);
  state.lastFrameMs = nowMs;

  if (state.plugged && state.frozenTime === null) {
    state.uTime += dtSec;
  }

  if (state.playing) {
    const durSec = Math.max(state.durationMs / 1000, 0.15);
    state.progress += (dtSec / durSec) * state.speed;
    if (state.progress >= 1.0) {
      if (state.loop) {
        state.progress = 0.0;
      } else {
        state.progress = 1.0;
        state.playing = false;
        dom.btnPlay.textContent = '播放';
      }
    }
    dom.rngProgress.value = String(state.progress);
    dom.progressValue.textContent = `p = ${state.progress.toFixed(3)}`;
  }

  renderOnce(nowMs).then(() => {
    if (shouldRunRafLoop()) {
      state.rafId = requestAnimationFrame(onAnimationFrame);
    } else {
      stopRafLoop();
    }
  });
}

async function applyDemo(demoId, options = {}) {
  const demo = DEMOS[demoId];
  if (!demo) return;

  state.activeDemo = demoId;
  state.from = { ...demo.from };
  state.to = { ...demo.to };
  state.overrides.from = { grade: null, focus: null };
  state.overrides.to = { grade: null, focus: null };
  state.transition = demo.transition;
  state.durationMs = demo.durationMs;
  state.staticTimeText = options.staticTimeText !== undefined ? options.staticTimeText : (demo.staticTimeText || null);

  if (typeof options.progress === 'number') {
    state.progress = Math.max(0, Math.min(1, options.progress));
    state.playing = false;
  } else if (demo.settled) {
    state.progress = demo.defaultProgress ?? 1.0;
    state.playing = false;
  } else {
    state.progress = 0.0;
    state.playing = options.autoplay !== false;
  }

  if (typeof options.frozenTime === 'number') {
    state.frozenTime = options.frozenTime;
    state.uTime = options.frozenTime;
  } else if (!options.keepFrozenTime) {
    state.frozenTime = null;
  }

  syncUiControls();
  await preloadCurrentTextures();
  await renderOnce(performance.now());
  ensureRafLoop();
}

function setUiHidden(hidden) {
  state.uiHidden = hidden;
  document.body.classList.toggle('ui-hidden', hidden);
  if (!state.uiHardHidden) {
    dom.reopenBtn.classList.toggle('hidden', !hidden);
  }
}

function bindEvents() {
  // Hide/show drawer
  dom.btnHideDrawer.addEventListener('click', () => setUiHidden(true));
  dom.reopenBtn.addEventListener('click', () => setUiHidden(false));

  window.addEventListener('keydown', (e) => {
    if (e.target && ['INPUT', 'SELECT', 'TEXTAREA'].includes(e.target.tagName)) return;
    if (e.key === 'h' || e.key === 'H') {
      state.uiHardHidden = false;
      document.body.classList.remove('ui-hard-hidden');
      setUiHidden(!state.uiHidden);
    } else if (e.key === ' ') {
      e.preventDefault();
      dom.btnPlay.click();
    }
  });

  // Signature demo buttons
  dom.demoGrid.addEventListener('click', (e) => {
    const btn = e.target.closest('.demo-btn');
    if (!btn) return;
    applyDemo(btn.dataset.demo, { autoplay: true, staticTimeText: null });
  });

  // Transition selector
  dom.selTransition.addEventListener('change', () => {
    state.transition = dom.selTransition.value;
    state.activeDemo = '';
    syncUiControls();
    requestSingleRender();
  });

  // High-precision progress slider
  dom.rngProgress.addEventListener('input', () => {
    state.progress = parseFloat(dom.rngProgress.value);
    state.playing = false;
    dom.btnPlay.textContent = '播放';
    dom.progressValue.textContent = `p = ${state.progress.toFixed(3)}`;
    requestSingleRender();
    if (!shouldRunRafLoop()) stopRafLoop();
  });

  // Quick progress tick buttons
  document.querySelectorAll('.tick-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.progress = parseFloat(btn.dataset.p);
      state.playing = false;
      dom.btnPlay.textContent = '播放';
      dom.rngProgress.value = String(state.progress);
      dom.progressValue.textContent = `p = ${state.progress.toFixed(3)}`;
      requestSingleRender();
      if (!shouldRunRafLoop()) stopRafLoop();
    });
  });

  // Play / Pause
  dom.btnPlay.addEventListener('click', () => {
    state.frozenTime = null;
    if (!state.playing) {
      if (state.progress >= 0.999) {
        state.progress = 0.0;
      }
      state.playing = true;
      dom.btnPlay.textContent = '暂停';
      ensureRafLoop();
    } else {
      state.playing = false;
      dom.btnPlay.textContent = '播放';
      if (!shouldRunRafLoop()) stopRafLoop();
    }
  });

  // Replay
  dom.btnReplay.addEventListener('click', () => {
    state.frozenTime = null;
    state.progress = 0.0;
    state.playing = true;
    dom.btnPlay.textContent = '暂停';
    dom.rngProgress.value = '0';
    dom.progressValue.textContent = 'p = 0.000';
    ensureRafLoop();
  });

  // Swap From <-> To
  dom.btnSwap.addEventListener('click', async () => {
    const tmp = state.from;
    state.from = state.to;
    state.to = tmp;
    const tmpOv = state.overrides.from;
    state.overrides.from = state.overrides.to;
    state.overrides.to = tmpOv;
    state.activeDemo = '';
    syncUiControls();
    await preloadCurrentTextures();
    requestSingleRender();
  });

  // Loop
  dom.chkLoop.addEventListener('change', () => {
    state.loop = dom.chkLoop.checked;
  });

  // Speed
  dom.speedGroup.addEventListener('click', (e) => {
    const btn = e.target.closest('button');
    if (!btn) return;
    state.speed = Number(btn.dataset.speed);
    for (const b of dom.speedGroup.querySelectorAll('button')) {
      b.classList.toggle('active', b === btn);
    }
  });

  // Duration
  dom.inpDuration.addEventListener('change', () => {
    const val = Math.max(200, Math.min(15000, parseInt(dom.inpDuration.value, 10) || 3000));
    state.durationMs = val;
    dom.inpDuration.value = String(val);
  });

  // Endpoint selectors
  const bindSide = (side, selPack, selVar, selArt) => {
    selPack.addEventListener('change', async () => {
      state[side].pack = selPack.value;
      state[side].variant = '';
      state[side].artwork = '';
      state.overrides[side] = { grade: null, focus: null };
      state.activeDemo = '';
      syncUiControls();
      await preloadCurrentTextures();
      requestSingleRender();
    });
    selVar.addEventListener('change', async () => {
      state[side].variant = selVar.value;
      state[side].artwork = '';
      state.overrides[side] = { grade: null, focus: null };
      state.activeDemo = '';
      syncUiControls();
      await preloadCurrentTextures();
      requestSingleRender();
    });
    selArt.addEventListener('change', async () => {
      state[side].artwork = selArt.value;
      state.overrides[side] = { grade: null, focus: null };
      state.activeDemo = '';
      syncUiControls();
      await preloadCurrentTextures();
      requestSingleRender();
    });
  };
  bindSide('from', dom.selFromPack, dom.selFromVariant, dom.selFromArt);
  bindSide('to', dom.selToPack, dom.selToVariant, dom.selToArt);

  // Grade target toggle
  dom.gradeTargetGroup.addEventListener('click', (e) => {
    const btn = e.target.closest('button');
    if (!btn) return;
    state.gradeTarget = btn.dataset.target;
    for (const b of dom.gradeTargetGroup.querySelectorAll('button')) {
      b.classList.toggle('active', b === btn);
    }
    syncGradeControls();
  });

  // Grade sliders
  const bindSlider = (el, key) => {
    el.addEventListener('input', () => {
      const target = state.gradeTarget;
      const { fromEp, toEp } = getCurrentEndpoints();
      const base = (target === 'from' ? fromEp : toEp).grade;
      if (!state.overrides[target].grade) {
        state.overrides[target].grade = { ...base };
      }
      state.overrides[target].grade[key] = parseFloat(el.value);
      syncGradeControls();
      requestSingleRender();
    });
  };
  bindSlider(dom.rngSat, 'saturation');
  bindSlider(dom.rngExp, 'exposure');
  bindSlider(dom.rngTemp, 'temperature');
  bindSlider(dom.rngCont, 'contrast');
  bindSlider(dom.rngVig, 'vignette');

  // Focus picker
  dom.btnPickFocus.addEventListener('click', () => {
    state.pickingFocus = !state.pickingFocus;
    dom.btnPickFocus.classList.toggle('active', state.pickingFocus);
    canvasWrap.classList.toggle('picking-focus', state.pickingFocus);
    syncGradeControls();
  });

  canvasWrap.addEventListener('click', (e) => {
    if (!state.pickingFocus) return;
    const rect = canvasWrap.getBoundingClientRect();
    const fx = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
    const fy = Math.max(0, Math.min(1, (e.clientY - rect.top) / rect.height));
    state.overrides[state.gradeTarget].focus = [
      Number(fx.toFixed(3)),
      Number(fy.toFixed(3)),
    ];
    syncGradeControls();
    requestSingleRender();
    showToast(`已更新 ${state.gradeTarget.toUpperCase()} focus: [${fx.toFixed(2)}, ${fy.toFixed(2)}]`);
  });

  // Reset grade/focus overrides
  dom.btnResetGrade.addEventListener('click', () => {
    state.overrides[state.gradeTarget] = { grade: null, focus: null };
    syncGradeControls();
    requestSingleRender();
    showToast(`已重置 ${state.gradeTarget.toUpperCase()} 调色与焦点`);
  });

  // Copy preset JSON
  dom.btnCopyJson.addEventListener('click', async () => {
    const { fromEp, toEp } = getCurrentEndpoints();
    const targetEp = state.gradeTarget === 'from' ? fromEp : toEp;
    const snippet = {
      target: {
        pack: targetEp.packId,
        variant: targetEp.variantId,
        ...(targetEp.artworkId ? { artwork: targetEp.artworkId } : {}),
      },
      focus: targetEp.focus,
      grade: targetEp.grade,
      transition: {
        shader: state.transition,
        duration_ms: state.durationMs,
      },
    };
    const jsonText = JSON.stringify(snippet, null, 2);
    try {
      await navigator.clipboard.writeText(jsonText);
      showToast('已复制当前预设 JSON 到剪贴板');
    } catch {
      const ta = document.createElement('textarea');
      ta.value = jsonText;
      document.body.appendChild(ta);
      ta.select();
      document.execCommand('copy');
      ta.remove();
      showToast('已复制当前预设 JSON');
    }
  });

  // Power policy toggle
  dom.powerGroup.addEventListener('click', (e) => {
    const btn = e.target.closest('button');
    if (!btn) return;
    state.plugged = btn.dataset.plugged === '1';
    if (!state.plugged && state.durationMs > 1000) {
      // Keep user's explicit duration untouched, just reflect ECO policy in status
    }
    syncUiControls();
    renderOnce(performance.now()).then(() => {
      if (shouldRunRafLoop()) {
        ensureRafLoop();
      } else {
        stopRafLoop();
      }
    });
  });

  // Resolution toggle
  dom.resGroup.addEventListener('click', (e) => {
    const btn = e.target.closest('button');
    if (!btn) return;
    state.resMode = btn.dataset.res;
    if (state.resMode === 'native') {
      engine.setCanvasResolution(3040, 1904);
    } else {
      engine.setCanvasResolution(1520, 952);
    }
    syncUiControls();
    requestSingleRender();
  });

  // HUD controls
  dom.chkHud.addEventListener('change', () => {
    state.hudEnabled = dom.chkHud.checked;
    const { fromEp, toEp } = getCurrentEndpoints();
    updateHudOverlay(fromEp, toEp);
  });

  dom.selHudAnchor.addEventListener('change', () => {
    state.hudAnchor = dom.selHudAnchor.value;
    const { fromEp, toEp } = getCurrentEndpoints();
    updateHudOverlay(fromEp, toEp);
  });

  if (dom.chkLauncherSim) {
    dom.chkLauncherSim.addEventListener('change', () => {
      state.launcherSimEnabled = dom.chkLauncherSim.checked;
      const { fromEp, toEp } = getCurrentEndpoints();
      updateHudOverlay(fromEp, toEp);
    });
  }

  // Manual trigger for pixel selftest
  dom.btnRunSelftest.addEventListener('click', async () => {
    await launchSelftest();
  });

  const closeSelftestBtn = document.getElementById('btn-close-selftest');
  closeSelftestBtn.addEventListener('click', () => {
    document.getElementById('selftest-overlay').classList.add('hidden');
  });
}

async function launchSelftest() {
  stopRafLoop();
  state.playing = false;
  const mod = await import('./selftest.js');
  const result = await mod.runSelftest(engine);
  // Restore canvas to signature osc_line mid frame after selftest
  await applyDemo('osc_line', {
    progress: 0.45,
    frozenTime: 12.5,
    autoplay: false,
    staticTimeText: '18:00',
  });
  window.__frameReady = true;
  return result;
}

function waitPaintFrames() {
  return new Promise((resolve) => {
    requestAnimationFrame(() => requestAnimationFrame(resolve));
  });
}

async function boot() {
  window.__frameReady = false;
  const params = new URLSearchParams(window.location.search);
  const selftestMode = params.get('selftest') === '1';
  const hideUiParam = params.get('hideui') === '1';
  const hudParam = params.get('hud');
  const demoParam = params.get('demo');
  const pParam = params.get('p');
  const timeParam = params.get('time');
  const pluggedParam = params.get('plugged');
  const resParam = params.get('res');

  if (hideUiParam) {
    state.uiHardHidden = true;
    state.uiHidden = true;
    document.body.classList.add('ui-hidden', 'ui-hard-hidden');
  }
  if (hudParam === '0') {
    state.hudEnabled = false;
  }
  if (pluggedParam === '0') {
    state.plugged = false;
  }

  engine = new Y700Engine(canvas);
  window.__y700Engine = engine;

  if (!selftestMode && (resParam === 'native' || resParam === '3040')) {
    state.resMode = 'native';
    engine.setCanvasResolution(3040, 1904);
  } else {
    state.resMode = 'preview';
    engine.setCanvasResolution(1520, 952);
  }

  await engine.loadPacksIndex();
  const artCount = engine.packs.reduce((sum, p) => {
    const vars = Object.values(p.pack.variants || {});
    return sum + vars.reduce((s, v) => s + (Array.isArray(v.artworks) ? v.artworks.length : 0), 0);
  }, 0);
  dom.packsCountBadge.textContent = `${engine.packs.length} 套主题 · ${artCount} 幅原画`;

  bindEvents();
  syncUiControls();

  if (selftestMode) {
    await launchSelftest();
    return;
  }

  const targetDemo = demoParam && DEMOS[demoParam] ? demoParam : 'osc_line';
  const hasExplicitP = pParam !== null && pParam !== '' && Number.isFinite(Number(pParam));
  const hasExplicitTime = timeParam !== null && timeParam !== '' && Number.isFinite(Number(timeParam));

  if (hasExplicitP) {
    const frozenT = hasExplicitTime ? Number(timeParam) : 12.5;
    await applyDemo(targetDemo, {
      progress: Number(pParam),
      frozenTime: frozenT,
      autoplay: false,
      staticTimeText: DEMOS[targetDemo].staticTimeText || '18:00',
    });
    engine.gl.finish();
    await waitPaintFrames();
    window.__frameReady = true;
  } else {
    if (hasExplicitTime) {
      state.uTime = Number(timeParam);
    }
    await applyDemo(targetDemo, {
      autoplay: !DEMOS[targetDemo].settled,
      staticTimeText: null,
    });
    engine.gl.finish();
    await waitPaintFrames();
    window.__frameReady = true;
  }
}

boot().catch((err) => {
  console.error('[Y700 Studio] Fatal boot error:', err);
  window.__selftest = {
    done: true,
    pass: false,
    error: String(err && err.message ? err.message : err),
    summary: { error: String(err && err.message ? err.message : err) },
    checks: [],
  };
  showToast(`启动失败: ${err.message}`);
});
