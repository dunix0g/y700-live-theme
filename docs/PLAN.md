# Y700 多风格动态主题与巧思转场引擎 — 阶段 1 技术蓝图与接口契约

> 本文档固化阶段 1 的核心规格、已实测的双端同源 GLSL Uniform 接口、回环桥协议以及 M3–M6 Android 引擎与 CI 施工蓝图。阶段 1A（M0–M2，检查点 A）已完工并通过验收，详见 [../handoff.md](../handoff.md)。

---

## 1. 目标与硬件底座

- **目标设备**：Lenovo Legion Y700 Gen 4（`TB322FC`，`ZUXOS 1.5.10.358`，Android 16 / API 36，横屏 `3040×1904` / 竖屏 `1904×3040`，165Hz LCD）。
- **桌面生态**：保留原厂 `com.zui.launcher (18.1.0)`、`Arcticons Material You` 图标包、`ColorBlendr` 动态 Monet 叠加层与系统 `Mochi Mono` 字体。
- **阶段划分**：
  - **阶段 1（当前主攻）**：原生 `WallpaperService` 引擎底座 + 外置 JSON 灵活状态机 + `EXTRA_PLUGGED` 电源双档 + 轻量静态排版叠层 + 切换 UI + 5 套主题（及 Slot 6+ 扩展槽位）与 6+1 种因果转场 + 图标重着色联动。
  - **阶段 2（后置）**：桌面画布内动态控件滑移重排。
  - **阶段 3（后置）**：私人补充图标包。

---

## 2. 双端同源 GLSL ES 3.00 精确接口契约（Android GLES3 必须 1:1 对齐）

所有着色器位于 `shaders/`，统一以 `#version 300 es` + `precision highp float;` + `#include "lib/xxx.glsl"` 编写。构建期将 `shaders/` 与 `packs/` 复制到 `android/app/src/main/assets/`。

### 2.1 坐标与纹理方向铁律
1. **顶点着色器**：全屏三角形或双三角形 Quad，输出 `out vec2 vUv;`（左下 `(0.0, 0.0)`，右上 `(1.0, 1.0)`）。
2. **JSON 视觉坐标转换**：JSON 中 `focus: [fx, fy]` 与 `osc.y` 均以屏幕左上 `(0, 0)` 为原点；渲染器上传 Uniform 时统一转换：
   - `uFocus = vec2(fx, 1.0 - fy)`
   - `uOscCfg = vec4(1.0 - osc.y, osc.amp, osc.freq, osc.speed)`
3. **外部图片纹理方向**：
   - WebGL2 保持 `UNPACK_FLIP_Y_WEBGL = false`，与 Android `GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)` 内存行序完全一致（图片顶行在纹理 `t = 0.0`）。
   - `gallery.frag` 与 `riso.frag` 已在着色器内部执行 `vec2(artUv.x, 1.0 - artUv.y)` 采样，Android 侧上传 `Bitmap` 时**切勿额外上下翻转**。
   - 场景 FBO 输出纹理（`uFrom`、`uTo`）在转场 Pass 中直接按 `vUv` 采样。
4. **像素主题强制 `GL_NEAREST` FBO**：
   - 当 `variant.sampling == "nearest"` 或 `scene == "pixel_rooftop"` 时，按屏幕方向分配逻辑 FBO：
     - 横屏 `w >= h`：`380 × 238`（在 `3040×1904` 上精确 `×8` 整数放大）
     - 竖屏 `h > w`：`238 × 380`（在 `1904×3040` 上精确 `×8` 整数放大）
   - FBO 颜色附件纹理必须设置 `GL_TEXTURE_MIN_FILTER = GL_NEAREST` 与 `GL_TEXTURE_MAG_FILTER = GL_NEAREST`。

### 2.2 场景着色器真实 Uniform 清单（`shaders/scenes/*.frag`）

| Uniform 名称 | 类型 | 含义与默认值 |
|---|---|---|
| `uResolution` | `vec2` | 当前目标 FBO 像素尺寸（像素主题为 `380x238`/`238x380`，其余为屏幕尺寸） |
| `uTime` | `float` | 连续秒数（同帧场景 Pass 与转场 Pass 必须传入完全相同的 `uTime`） |
| `uPlugged` | `float` | `1.0` 已插电（微动开启）；`0.0` 未插电（静止） |
| `uFocus` | `vec2` | 已转为 GL 坐标的焦点 `vec2(fx, 1.0 - fy)` |
| `uArtTex` | `sampler2D` | 纹理单元 0：画师原画纹理（可选） |
| `uHasArt` | `float` | `1.0` 已绑定原画纹理；`0.0` 走程序化兜底 |
| `uArtSize` | `vec2` | 原画实际像素宽高（如 `3040, 1904`） |
| `uColorBg` | `vec3` | `params.uBg`（归一化 RGB `0..1`） |
| `uColorInk` | `vec3` | `params.uInk` |
| `uColorAccent` | `vec3` | `params.uAccent` |
| `uColorSub` | `vec3` | `params.uSub` |
| `uOscCfg` | `vec4` | `(1.0 - osc.y, osc.amp, osc.freq, osc.speed)`，默认 `(0.36, 0.028, 3.0, 0.24)` |
| `uOscWidthPx` | `float` | `osc.width_px`，默认 `1.6`（着色器内部乘 `uResolution.y / 952.0`） |
| `uGrade` | `vec4` | `(saturation, exposure, temperature, contrast)` |
| `uVignette` | `float` | `grade.vignette` |
| `uPalette[16]` | `vec3[16]` | 像素剧场 16 色索引调色板 |
| `uSceneExtra` | `vec4` | `variant.extra` 4 浮点参数（riso 线数/深浅纸、tactical 日夜、pixel 模式/星窗/影时间） |

### 2.3 转场着色器真实 Uniform 清单（`shaders/transitions/*.frag`）

| Uniform 名称 | 类型 | 含义与默认值 |
|---|---|---|
| `uFrom` | `sampler2D` | 纹理单元 0：旧场景 FBO 颜色纹理 |
| `uTo` | `sampler2D` | 纹理单元 1：新场景 FBO 颜色纹理 |
| `uProgress` | `float` | `0.0 .. 1.0` |
| `uTime` | `float` | 与同帧场景 Pass 完全一致的秒数（保障 `osc_line` 与 `telemetry` 相位精确锁定） |
| `uPlugged` | `float` | `1.0` 插电 / `0.0` 未插电 |
| `uResolution` | `vec2` | 屏幕输出帧缓冲像素尺寸 |
| `uFocusFrom` | `vec2` | 旧场景焦点（GL 坐标） |
| `uFocusTo` | `vec2` | 目标场景焦点（GL 坐标） |
| `uOscCfg` | `vec4` | 目标（或源）预设的 `osc` 配置（GL 坐标） |
| `uOscWidthPx` | `float` | `osc.width_px`（默认 `1.6`） |
| `uAccentTo` / `uBgTo` / `uInkTo` / `uSubTo` | `vec3` | 目标场景配色 |
| `uLogicalSize` | `vec2` | 像素网格逻辑尺寸（横屏 `380, 238` / 竖屏 `238, 380`） |
| `uParams[2]` | `vec4[2]` | `uParams[0].x = 1.0` 表示 `:reverse` 反向模式（`0.0` 正向）；`uParams[0].y = 1.0` 强度 |

---

## 3. 容器回环桥 HTTP 协议（`http://127.0.0.1:47700`）

- `GET /healthz` → `{"ok": true, "service": "y700-live-bridge"}`
- `GET /packs/index.json` → 返回所有已合并主题包（`packs-private` 优先覆盖 `packs`）的 `pack` 对象与文件 `sha256`、`size` 清单，以及 `profiles` 清单。
- `GET /packs/<pack_id>/<relpath>` → 按清单下载 `pack.json`、`art/*.jpg` 或自定义 `shaders/*.frag`。
- `GET /apk/latest.apk` → 提供 `dist/latest.apk` 下载安装。
- `POST /events`（`<= 4096` 字节）→ 上报 `{"type":"transition_done","pack":"...","variant":"...","primary":"#RRGGBB","manual":true,"ts":1735500000}`，由桥侧 `IconReloadCoordinator` 去抖 `4.5s` + 同色去重 + 冷却限频 + `app-focus` 前台保护后触发 `y700-ctl ztool-reload-ui launcher-icons`。
- `POST /status`（`<= 4096` 字节）& `GET /status` → 引擎上报 `pack`、`variant`、`plugged`、`visible`、`target_fps`、`frames_rendered_total`。

---

## 4. M3 Android 工程施工蓝图（`android/`，无 AndroidX）

### 4.1 目录与构建配置
```text
android/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
└── app/
    ├── build.gradle.kts              # AGP 8.13.2, Kotlin 2.2.0, compileSdk/targetSdk 36, minSdk 34
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── assets/               # 构建期同步 shaders/ 与 packs/（.gitignore 或 gradle sync task）
        │   ├── res/
        │   │   ├── xml/wallpaper.xml
        │   │   ├── xml/network_security_config.xml
        │   │   └── values/strings.xml
        │   └── kotlin/local/y700/livetheme/
        │       ├── core/{PackModels,PackParser,RuleEngine,PowerPolicy,ShaderPreprocessor}.kt
        │       ├── data/{PackRepository,BridgeClient,StateStore}.kt
        │       ├── gl/{GlWallpaperThread,SceneTransitionRenderer,GlProgram,OffscreenFbo}.kt
        │       ├── overlay/InfoOverlayRenderer.kt
        │       ├── service/{Y700LiveWallpaperService,PowerMonitor,ClockAlarmTicker}.kt
        │       └── ui/{SwitcherActivity,QuickSwitchTileService}.kt
        └── test/kotlin/local/y700/livetheme/core/
            ├── PowerPolicyTest.kt
            ├── RuleEngineTest.kt
            ├── ShaderPreprocessorTest.kt
            └── PackParserTest.kt
```

### 4.2 关键实现细则
1. **`PowerPolicy.kt`（硬约束）**：
   - `fun isPlugged(extraPlugged: Int): Boolean = extraPlugged != 0`（覆盖 `BATTERY_PLUGGED_AC`、`USB`、`WIRELESS`、`DOCK`；**严禁检查 `BATTERY_STATUS_CHARGING`**）。
   - 插电可见：`targetFps = 60`（165Hz 面板上 `Choreographer` 回调检查 `frameTimeNanos - lastRenderNanos >= 16_000_000L` 后绘制）。
   - 不可见（息屏或全屏游戏）：`Choreographer.removeFrameCallback` 彻底挂起，`targetFps = 0`。
   - 未插电可见静止态：不注册 `Choreographer` 回调（真 `0 fps`）；仅在 `onSurfaceChanged`、`onVisibilityChanged(true)`、`ACTION_TIME_TICK`（若时钟叠层开启）或切换触发时绘制。未插电手动切换运行一次 `420ms` `crossfade`（或按配置 `snap` 单帧落定）后立刻注销回调并释放过渡 FBO；定时切换直接 `snap` 单帧。
2. **`PackRepository.kt`（Slot 6+ 零重编译发现）**：
   - 合并扫描三层根目录（高优先级覆盖低优先级）：
     1. `context.filesDir/packs/`（回环桥按 `sha256` 原子同步：下载到 `.tmp` 后 `renameTo`）
     2. `context.getExternalFilesDir("packs")`（免权限外部扩展目录，直接放第 6+ 套主题目录）
     3. `assets/packs/`（内置程序化兜底包）
   - 单包解析失败捕获异常记录至 `packErrors: Map<String, String>` 供 `SwitcherActivity` 展示，绝不崩溃。
3. **`Y700LiveWallpaperService.kt`**：
   - 实现 `onComputeColors()`：返回当前活跃变体/画作的 `WallpaperColors(Color.valueOf(primary), Color.valueOf(secondary), Color.valueOf(tertiary), colorHints)`（API 34+ 直接支持 `HINT_SUPPORTS_DARK_THEME` 与 `HINT_SUPPORTS_DARK_TEXT`）。
   - 仅在转场 `Settled` 时调用一次 `notifyColorsChanged()`，避免转场中频繁抖动 Monet 叠加层；随后通过 `BridgeClient.postTransitionDone(...)` 通知回环桥。
   - 监听 `StateStore` 单例变化，与同进程 `SwitcherActivity`、`QuickSwitchTileService` 实时联动。
4. **`InfoOverlayRenderer.kt`**：
   - 仅在分钟变化、电量变化或预设切换时，用原生 `Canvas` + `Typeface.DEFAULT`（自动沿用宿主 `Mochi Mono`）绘制紧凑的 `Bitmap` 纹理并上传至 GL；按 `overlay.anchor` 自动预留 ZUXOS 状态栏与底部任务栏安全边距。
5. **`SwitcherActivity.kt`**：
   - 纯 Android 原生 View（零 AndroidX / Compose 体积膨胀），暗色仪表风格，提供：
     - 顶部实时诊断栏（当前主题/变体、插电/未插电档位、目标 FPS、累计渲染帧数、回环桥状态）；
     - 「设为动态壁纸」按钮（`WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER` + `EXTRA_LIVE_WALLPAPER_COMPONENT`）与「同步本地画师包」按钮；
     - Profile 下拉选择器（`default` / `gallery_daynight` / `pixel_cycle`）+ 主题与变体卡片网格（含画廊 9 图点选与 Slot 6+ 扩展包）；
     - 饱和度/曝光/色温微调覆写滑杆 + 错误包诊断区。

---

## 5. M4 公开仓与 GitHub Actions 签名流水线

### 5.1 本地生成一致性 PKCS12 签名库（不入库）
```bash
mkdir -p ~/.config/y700-live
openssl req -x509 -newkey rsa:2048 -nodes \
  -keyout ~/.config/y700-live/release.key \
  -out ~/.config/y700-live/release.crt \
  -days 3650 -subj "/CN=Y700 Live Theme"
openssl pkcs12 -export \
  -inkey ~/.config/y700-live/release.key \
  -in ~/.config/y700-live/release.crt \
  -name y700live \
  -out ~/.config/y700-live/release.p12
chmod 600 ~/.config/y700-live/release.*
```
随后使用 `gh secret set` 将 `KEYSTORE_B64`、`KEYSTORE_PASS`、`KEY_ALIAS`、`KEY_PASS` 写入公开仓 `dunix0g/y700-live-theme`。

### 5.2 `.github/workflows/android.yml` 关键门禁
1. `python3 tools/check_public_safety.py`
2. `python3 tools/validate_packs.py packs`
3. `python3 -I -B -m unittest discover -s tools/tests -v`
4. 同步 `shaders/` 与 `packs/` 到 `android/app/src/main/assets/`
5. `actions/setup-java@v4`（Temurin 17）+ `gradle/actions/setup-gradle@v4`（`8.14.3`）
6. `gradle -p android test lintDebug`
7. 仅在 `github.event_name != 'pull_request'` 且 `github.repository == 'dunix0g/y700-live-theme'` 时解码 `KEYSTORE_B64` 并运行 `gradle -p android assembleRelease`，上传 `app-release.apk` Artifact。

---

## 6. M5 真机验收检查表

- [x] 平板安装并设为动态壁纸（主屏幕和锁定屏幕双屏常驻），无闪退。
- [x] 执行 `y700-ctl wp-switch off`，并在 `/home/dev/workspace/y700-beautify/TOOLING.md` 旧静态红线旁追加演进注记（不删原文）。
- [x] 同步本地 9 张 `3040×1904` 原画成功（增量 SHA-256，二次同步 0 重复下载）。
- [x] **60% 停充实测**：插电且处于 60% 停充保护（`AC powered: true, status: 4 NOT_CHARGING, level: 59%`）时，`GET /status` 实测 `plugged: true, target_fps: 60`（`60.0 FPS`）；全屏 App 遮挡后 `visible: false`，`frames_rendered_total` 停止增长。
- [x] **拔电 0fps 保电实测**：物理拔电静置桌面时 `plugged: false, target_fps: 0`，整分仅 `:00` 绘 1 帧，非分钟跳变期间（41 秒 / 35 秒）帧数增量为 `0`，HUD 显示 `ECO // STATIC · 0FPS`。
- [x] **图标重着色与清库重载实测**：回环桥已切至 `ztool-reload-ui launcher-icons`（`4.5s` 去抖 + 同色跳过），实测删除 `app_icons.db` 重载后 `Arcticons Material You` 保持完整生效且随莫奈叠加层由 `#7FA2D1` 变为暗暮紫 `#382B44`。
