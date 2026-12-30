# Y700 Live Theme 交接与进度手册

> **最后更新**：2026-12-29（M3 Android 原生引擎 + M4 公开仓与 GitHub Actions 签名构建已全绿通过，`dist/latest.apk` 已通过 `127.0.0.1:47700` 就绪，待机主平板安装并首次激活后进入 M5–M6 验收）

## 1. 当前开发起点

- **仓库目录**：`/home/dev/workspace/y700-live/`（已关联 GitHub 公开仓 `https://github.com/dunix0g/y700-live-theme`，`main` 分支已推送并通过 Actions CI）。
- **已完成阶段**：
  - **阶段 1A（M0–M2，检查点 A）**：共享 GLSL ES 3.00 场景/转场着色器、5 套主题包 + 3 套状态机 Profile、本地 9 张画师原画池、`127.0.0.1:47700` 回环桥与 WebGL2 预览台均已通过验收。
  - **阶段 1B（M3–M4，签名 APK 构建交付）**：零 AndroidX 原生 Android GLES3 动态壁纸引擎（`android/` 18 个主源码文件 + 4 组 JVM 单测）、`.github/workflows/android.yml`、本地 PKCS12 签名库（`~/.config/y700-live/release.p12`，未入库）及 GitHub Actions Run `52673609868` 全部通过（Python 三门禁 + `gradle -p android test lintDebug` + `assembleRelease` + `apksigner verify` v2 通过），签名包已下载落盘至 `dist/latest.apk`（`2.3 MiB`，`sha256: ee9bb37e21fa88402113b1c71261c754100c9bc707a608d127dfc3e0d431f87e`）。
- **回环桥实时状态**：`bin/y700-live-bridge` 正在 `127.0.0.1:47700` 后台运行：
  - 签名 APK 下载地址：[http://127.0.0.1:47700/apk/latest.apk](http://127.0.0.1:47700/apk/latest.apk)（实测 `HTTP 200`，`2369325` 字节）
  - WebGL2 预览台：[http://127.0.0.1:47700/preview/](http://127.0.0.1:47700/preview/)
- **下一步任务（M5 → M6）**：待机主在平板打开 `http://127.0.0.1:47700/apk/latest.apk` 安装并在 App 内点击「设为动态壁纸」确认激活后，执行 `y700-ctl wp-switch off`、`TOOLING.md` 演进注记、画师包同步与 60% 停充 / 拔电 `0fps` / 图标重着色实机验收，详见 [docs/PLAN.md](docs/PLAN.md)。

---

## 2. 已完成清单（M0–M2）与实测证据

### 文件清单
- **基础与安全门禁**：`LICENSE`（MIT）、`.gitignore`、`README.md`、`AGENTS.md`、`tools/check_public_safety.py`、`tools/validate_packs.py`。
- **主题包与状态机（`packs/` & `packs-private/`）**：
  - `packs/gallery/pack.json`（公开仓程序化水粉彩绘兜底）+ `packs-private/gallery/pack.json`（本地 `.gitignore` 隔离，含 9 张 `3040×1904` 真人画师原画及实测光源 `focus` 坐标与 Monet 配色）。
  - `packs/telemetry/pack.json`（模拟遥测 `night`/`day`）、`packs/riso/pack.json`（孔版波普 `day`/`night`）、`packs/tactical/pack.json`（战术机能 `night`/`day`）、`packs/pixel/pack.json`（像素剧场 `dawn`/`day`/`dusk`/`night`/`shadow` 5 套 16 色板，`sampling: nearest`, `logical_size: [380, 238]`）。
  - `packs/_template/pack.json`（Slot 6+ 零重编译扩展模板）。
  - `packs/_profiles/{default,gallery_daynight,pixel_cycle}.json`（3 套可切换规则状态机 Profile）。
- **双端同源 GLSL ES 3.00 着色器（`shaders/`）**：
  - `shaders/lib/`：`common.glsl`、`noise.glsl`、`grade.glsl`、`osc.glsl`、`halftone.glsl`、`bayer.glsl`、`polar.glsl`。
  - `shaders/scenes/`：`gallery.frag`、`telemetry.frag`、`riso.frag`、`tactical.frag`、`pixel_rooftop.frag`。
  - `shaders/transitions/`：`osc_line.frag`（一线成谱）、`riso_register.frag`（144-LPI 分色套印）、`radar_sweep.frag`（雷达扇扫 + Sobel 磷光轮廓 + `000°` 基准线）、`pixel_collapse.frag`（像素坍缩 + Bayer 重组 + `:reverse` 反向溶解）、`shadow_hour.frag`（00:00 影时间彩蛋）、`light_ripple.frag`（光源借位色温先行 + 笔触后现）、`crossfade.frag`（未插电短转场兜底）。
- **容器回环桥与测试**：`tools/bridge.py`、`bin/y700-live-bridge`、`tools/tests/test_bridge_and_packs.py`。
- **WebGL2 交互预览工作台**：`preview/{index.html,style.css,main.js,selftest.js}`。
- **检查点 A 视觉存档（`.gitignore` 排除）**：`state/checkpoint-a-screenshots/preview_*.png`（6 张 `1520×952` 实测关键帧）。

### 检查点 A 实测验证结果
- `python3 tools/check_public_safety.py` → **PASS**（0 违规）
- `python3 tools/validate_packs.py packs packs-private` → **PASS**（0 错误）
- `python3 -I -B -m unittest discover -s tools/tests -v` → **11/11 PASS**
- `ss -tln | grep 47700` → 仅绑定 `127.0.0.1:47700`
- WebGL2 `?selftest=1`（`agent-browser` 无头实测 `1520×952`, `uTime=12.5`）：
  - `pass = true`（`24/24` 检查通过，`12/12` 着色器零编译报错，控制台零错误）
  - 全部 8 种转场模式（含 `pixel_collapse:reverse`）`max_mse_p0 = 0`，`max_mse_p1 = 0`
  - **一线成谱连续性**：`osc_endpoint_max_diff = 0`（门限 `< 1/255`），`osc_settle_rmse = 0.000042`（门限 `< 0.025`）
  - **像素剧场 `GL_NEAREST` 锐度**：`pixel_intra_block_max_diff = 0`（200 个对齐 `4×4` 块零色差），`pixel_unique_colors = 16`

---

## 3. 待执行里程碑（M3 → M6）

### M3：原生 Android 动态壁纸引擎与切换 UI（`android/`）
- **构建栈**：Gradle `8.14.3`、AGP `8.13.2`、Kotlin `2.2.0`、JDK `17`、`compileSdk = 36`、`targetSdk = 36`、`minSdk = 34`；包名 `local.y700.livetheme`；**运行时零 AndroidX 依赖**（仅 `kotlin-stdlib`）；测试依赖 `junit:4.13.2` 与 `org.json:json`。
- **网络安全与权限**：仅声明 `android.permission.INTERNET` 与 `android.software.live_wallpaper`；`res/xml/network_security_config.xml` 全局禁止明文，**仅对 `127.0.0.1` 放行明文回环**。
- **核心模块**（完整类名、Uniform 契约与实现细则见 [docs/PLAN.md](docs/PLAN.md)）：
  - `core/`：`PackModels.kt`、`PackParser.kt`、`RuleEngine.kt`、`PowerPolicy.kt`（严格 `extraPlugged != 0`）、`ShaderPreprocessor.kt`
  - `data/`：`PackRepository.kt`（合并 `assets/packs`、`getExternalFilesDir("packs")` 与 `filesDir/packs`）、`BridgeClient.kt`（增量按 `sha256` 同步 `/packs/index.json`，上报 `/events` 与 `/status`）
  - `gl/`：`GlWallpaperThread.kt`（`EGL14` ES3 + `Choreographer` 165Hz→60fps 节流，不可见或未插电静止彻底注销回调实现真 `0fps`）、`SceneTransitionRenderer.kt`（严格对齐 `docs/PLAN.md` 的 Uniform 表、像素主题强制 `380×238`/`238×380` `GL_NEAREST` FBO）
  - `overlay/`：`InfoOverlayRenderer.kt`（原生 `Canvas` + `Typeface.DEFAULT` 继承系统 `Mochi Mono`，按分钟重绘上传，避让 ZUXOS 状态栏与任务栏）
  - `service/`：`Y700LiveWallpaperService.kt`（`onComputeColors()` + 转场 `Settled` 单次 `notifyColorsChanged()`）、`PowerMonitor.kt`、`ClockAlarmTicker.kt`
  - `ui/`：`SwitcherActivity.kt`（主题卡片、Profile 切换、实时控色微调、同步本地画师包按钮、一键打开系统动态壁纸选择器、实时电源/帧数诊断条）、`QuickSwitchTileService.kt`（快捷设置磁贴）
- **JVM 单测**：`PowerPolicyTest`（含 60% 停充 `EXTRA_PLUGGED=AC` + `NOT_CHARGING` 用例）、`RuleEngineTest`、`ShaderPreprocessorTest`、`PackParserTest`。

### M4：公开仓、PKCS12 签名与 GitHub Actions 构建
1. 本地用 `openssl` 生成 `~/.config/y700-live/release.p12`（`chmod 600`，绝不入库）。
2. 编写 `.github/workflows/android.yml`：
   - 先跑 `check_public_safety.py`、`validate_packs.py packs`、`unittest`；
   - 构建期把 `shaders/` 与 `packs/` 复制到 `android/app/src/main/assets/`；
   - `actions/setup-java@v4`（Temurin 17）+ `gradle/actions/setup-gradle@v4`（`8.14.3`）；
   - 运行 `gradle -p android test lintDebug assembleRelease`；
   - 仅在 `push` / `workflow_dispatch`（非外部 PR）时解码 Secrets（`KEYSTORE_B64`、`KEYSTORE_PASS`、`KEY_ALIAS`、`KEY_PASS`）签名并上传 APK Artifact。
3. 再次执行 `python3 tools/check_public_safety.py` 确认 0 违规，执行 `gh repo create dunix0g/y700-live-theme --public`、写入 4 个 Secrets、提交并推送 `main`，`gh run watch` 验证全绿后用 `gh run download` 落盘至 `dist/latest.apk`。

### M5–M6：真机安装、停静态轮换与验收交付
1. 机主在平板浏览器打开 `http://127.0.0.1:47700/apk/latest.apk` 下载安装，并在 App 中点击「设为壁纸」于系统选择器确认。
2. 执行 `y700-ctl wp-switch off` 停用旧静态轮换器，并在宿主美化工具文档（`/home/dev/workspace/y700-beautify/TOOLING.md`）旧红线第 1 条下方追加非破坏性演进注记（不删原文）。
3. 在 App 内点击「同步本地画师包」拉取 9 张原画。
4. 实机核验：
   - 插电与 60% 停充保护激活（`NOT_CHARGING`）下，`GET /status` 均为 `plugged: true, target_fps: 60`；息屏或进全屏应用后 `visible: false`，`frames_rendered_total` 停止增长；
   - 拔电静置桌面时 `plugged: false, target_fps: 0`，非分钟跳变期间帧数增量为 `0`；
   - 跨色系切换触发 `ColorBlendr` 变色 + `bridge.log` 记录 `ztool-reload-ui launcher`，并用 `y700-ctl screen-cap` 实拍主屏肉眼复核 `Arcticons Material You` 图标重着色效果。

---

## 4. 运维与一键回退命令

- **回环桥启停**：
  ```bash
  /home/dev/workspace/y700-live/bin/y700-live-bridge start|stop|restart|status|logs
  ```
- **一键回退至原静态壁纸轮换方案**：
  ```bash
  y700-ctl wp-switch on
  y700-ctl wp-switch auto-force
  ```
- **若 `ZUX-ZTool` 重建 DexIndex 导致图标包失效**：
  ```bash
  y700-ctl ztool-icon-index fix
  y700-ctl ztool-reload-ui launcher
  ```
