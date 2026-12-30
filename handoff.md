# Y700 Live Theme 交接与进度手册

> **最后更新**：2026-12-30（`v1.2.0` 横屏双栏精密工程驾驶舱主控台 + `v1.1.0` 全机莫奈联动升级均已通过 Y700 Gen 4 真机实拍验收，现已在真机常驻运行）

## 1. 当前交付状态（阶段 1 + `v1.1.0` + `v1.2.0` 完工）

- **公开仓库**：`https://github.com/dunix0g/y700-live-theme`（`main` 分支，MIT 许可证，已通过安全三门禁与 GitHub Actions 全绿签名构建）。
- **当前真机版本（`v1.2.0` · `versionCode = 4`）**：
  - **CI 构建与签名产物**：代码提交 `37daacb`，GitHub Actions Run `52697137534`（1m55s 全绿：Python 安全与 12/12 单测 + Gradle JVM 单测含 `MonetPaletteDeriver` + `lintDebug` 0 错误 + `assembleRelease` + `apksigner` v2 通过），签名 APK 落盘 `dist/latest.apk`（`2,412,049` 字节，`sha256: c2acfaa0a86b43cc70269bc65d7ec33ecb63b45a6525dbab321c7a7f9eb6b022`），已通过 `y700-ctl apk-install y700-live/dist/latest.apk` 热更新安装。
  - **Stitch `design-to-code` 横屏双栏精密驾驶舱（`SwitcherActivity.kt`）**：
    - 对齐 Stitch 项目 `1664015331243250459` 的 `DESIGN.md` 暗色曜石色板与精修 Option 1 架构，100% 零 AndroidX 原生 View 实现，横屏 `4:8` 双栏一屏直达、竖屏/分屏通过 `onConfigurationChanged` 自动回退单列；
    - 顶栏集成双电源状态胶囊（`PLUGGED` / `ECO · 0 FPS`）、实时引擎遥测与 4 枚快捷按钮；左栏紧凑叠放「调度策略与开关」「实时调色微调覆写」与「莫奈色系与桌面联动预览」（由纯 Kotlin `MonetPaletteDeriver` 驱动 5 色块、无日期迷你 HUD、4 枚矢量线性图标及 `Slot 6+` 诊断尾行）；右栏为 5 大包自定义矢量插画矩阵 + 3×3 画廊原画真机缩略图矩阵（`LruCache` + 后台低采样率解码）；
    - 真机实拍 `v12_switcher_cockpit_twilight.png` 与 `v12_switcher_cockpit_cmf.png` 验证：`3040×1904` 一屏完整无底部裁切，点击 `暗夜波谱` 瞬间莫奈预览卡实时切换为 `CMF · ColorSpec 2026` 暖琥珀 5 色块与深琥珀棕底线性图标，9 幅本地画师原画微缩图全部正常加载。
- **`v1.1.0` 全机莫奈联动基础（`versionCode = 3`，已包含于 `v1.2.0`）**：
  - **CI 构建与签名产物**：代码提交 `290c9a7`，GitHub Actions Run `52688374407`（2m3s 全绿：`check_public_safety` + `validate_packs` + Python `12/12` + Gradle `test` + `lintDebug` + `assembleRelease` + `apksigner` v2 通过），签名 APK 落盘 `dist/latest.apk`（`2,380,093` 字节，`sha256: 4169d0db58ed642048ff7540903d04f07e1bacbbed815fbf4c744d1192461109`），已通过 `y700-ctl apk-install y700-live/dist/latest.apk` 热更新安装并完成 5 包 / 9 原画增量同步。
  - **R1 `MonetProfile` 与 ColorBlendr 显式广播**：5 套公开主题包及 9 张私人画师原画全部补齐 `monet` 区块（`telemetry:night` 主色从低饱和灰 `#2A2C31` 升级为 `#E8A23A` + `CMF` / `background_saturation=18`；`tactical:night` 使用 `CMF` / `background_saturation=12`）；`ColorBlendrBroadcaster` 在 `onCreate` 与转场落定（仅 `!isPreview`）发送显式广播 `com.drdisagree.colorblendr.action.APPLY_CONFIG`（`setPackage("com.drdisagree.colorblendr")`，extra `"config"` JSON），同时向回环桥 `/events` 上报 `dark_theme` 与 `monet`。
  - **R2 左下角 HUD 精简**：保留全部 5 套包 `overlay.enabled: true`、`anchor: "bottom-left"`（避让 Y700 主屏右侧 2×4 应用图标列），仅精简掉与左上角 `Smartspacer` 重复的 `"date"` 项（`items: ["time", "battery", "tag"]`）。
  - **R3/R4 回环桥重试与冷却优化**：维持 `ztool-reload-ui launcher-icons`、`4.5s` 去抖、`on_status_update` 与严格 **Fail-Closed** 门禁（`(keyguard is False) and (focus_pkg in ALLOWED_FOCUS_PKGS)`）；冷却下调为手动 `10s` / 自动 `300s`，新增 `10s` `_retry_timer` 主动重试队列、`monet.seed` 读取与可选 `y700-ctl ui-night` 探测；Python 单测 `12/12` 全通过。
  - **R5 WebGL2 莫奈桌面模拟器**：`preview/` 新增 `deriveMonetPalette` 与可开关 `#launcher-sim-overlay`（模拟 Y700 主屏 Smartspacer + 右侧应用网格 + Dock），`?selftest=1` 仍保持 `24/24` 全通过、0 控制台错误。
  - **ColorBlendr 宿主四项前置设置（已实机代点确认）**：
    1. `Settings → Advanced → Tasker integration`：**ON**；
    2. `Settings → Advanced → Update colors on screen off`：**OFF**；
    3. `Settings → Advanced → ColorSpec version`：**`2026`**（上游 `MonetStyle.kt` 要求 `colorSpecVersion == 2` 才解锁 `CMF`）；
    4. 关闭残留社区主题的 `Legacy color mapping`，并在 `Colors → Color palette` 重置色阶覆写后点击右下角 `Apply` 提交退出预览态（避免 `shadeOverrides` 锁死旧色阶及 `PreviewController.isPreviewActive` 屏蔽广播）。
  - **`v1.1.0` 三组跨色系亮屏实时重着色真机实测结果**：
    | 验收用例 | 目标场景 | `y700-ctl theme-status` 实测 | 回环桥 `/status` | 桌面图标实测采样（Vivaldi / Settings） |
    | --- | --- | --- | --- | --- |
    | Test A | `pixel:dusk`（像素剧场 · 夕烧） | `EXPRESSIVE` / `-5223840` (`#B04A60`) | `reload_count=2`, `#B04A60` | 底色 `#13353A` / 线条 `#FFD5DA`（`v11_home_pixel_dusk.png`） |
    | Test B | `telemetry:night`（暗夜波谱） | `CMF` / `-1531334` (`#E8A23A`) | `reload_count=3`, `#E8A23A`（验证 `10s` 手动冷却） | 底色 `#4B2E00` / 线条 `#FFD7A7`（`v11_home_telemetry_cmf.png`） |
    | Test C | `gallery:twilight / original_twilight_street`（原图基准） | `EXPRESSIVE` / `-7711060` (`#8A56AC`) | `reload_count=4`, `#8A56AC` | 底色 `#223523` / 线条 `#F2D6FF`（`v11_home_twilight_final.png`） |
- **历史已验收里程碑（M0–M6）**：
  - **阶段 1A（M0–M2，检查点 A）**：共享 GLSL ES 3.00 场景/转场着色器（7 公共库 + 5 场景 + 7 因果转场）、5 套外置主题包 + 3 套状态机 Profile、本地 `.gitignore` 隔离的 9 张 `3040×1904` 真人画师原画、`127.0.0.1:47700` 回环桥与 WebGL2 预览台（`?selftest=1` 24/24 通过）。
  - **阶段 1B（M3–M4，原生引擎与 CI）**：零 AndroidX 原生 Android GLES3 `WallpaperService` 工程与 4 组 JVM 单测、本地仓库外 PKCS12 签名库（`~/.config/y700-live/release.p12`，权限 `600`）、GitHub Actions 签名流水线（`v1.0.1` Run `52682455294` 全绿）。
  - **阶段 1C（M5–M6，真机联调与热修复验）**：
    - 旧静态壁纸轮换器已停用（`y700-ctl wp-switch off` -> `auto_enabled=0`，`00_original_twilight_street.jpg` 及静态池完整保留），已在 `/home/dev/workspace/y700-beautify/TOOLING.md` 硬性红线第 1 条下方追加非破坏性演进注记。
    - **60% 停充保护真机实测**：宿主 `y700-diag` 处于 `AC powered: true, status: 4 (BATTERY_STATUS_NOT_CHARGING), level: 59%` 状态下，`GET /status` 实测 `plugged: true, visible: true, target_fps: 60`（10 秒内帧数 `3053 -> 3653`，精确 `60.0 FPS`）；前台打开 `SwitcherActivity` 遮挡桌面后自动切换为 `visible: false, target_fps: 0` 且帧数锁定在 `3895` 零增长。
    - **Adreno 750 真机 GLSL 精度热修**：全部 12 份片元着色器补齐 `precision highp int;` 消除 Adreno 750 16 位 `mediump int` 溢出，实拍 `m5_home_pixel_fixed.png` 确认 `GL_NEAREST` 8× 锐利像素块完美呈现。
    - **物理拔电 `0fps` 静态保电真机实测（已通过）**：物理拔线后 `GET /status` 立即切换为 `plugged: false, visible: true, target_fps: 0`；整分跨度 `05:02:00Z -> 05:03:00Z` 仅在 `:00` 时钟跳变绘制 1 帧（`15655 -> 15656`），分钟内 41 秒静置帧数增量为 `0`，实拍 `m5_home_unplugged_eco.png` 显示 `BAT 59% · ECO // STATIC · 0FPS`；拔电手动切画落定后立即回归 `0fps`（35 秒增量 `0`）。
- **回环桥实时状态**：已由用户态 `systemd --user`（`y700-live-bridge.service`）在 `127.0.0.1:47700` 常驻托管；`bin/y700-live-bridge` 自动委托 `systemctl --user`（非交互 Shell 自动补齐 `XDG_RUNTIME_DIR`，无 unit 环境自动回退 PID 文件模式）：
  - 签名 APK 下载地址：[http://127.0.0.1:47700/apk/latest.apk](http://127.0.0.1:47700/apk/latest.apk)
  - WebGL2 预览台：[http://127.0.0.1:47700/preview/](http://127.0.0.1:47700/preview/)
  - 实时状态与重载遥测：[http://127.0.0.1:47700/status](http://127.0.0.1:47700/status)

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

- **回环桥启停（自动委托 `systemd --user` 的 `y700-live-bridge.service`，无 unit 时回退 PID 模式）**：
  ```bash
  /home/dev/workspace/y700-live/bin/y700-live-bridge start|stop|restart|status|logs
  ```
- **后续 CI 产出新包后容器内一键覆盖升级 APK**：
  ```bash
  y700-ctl apk-install y700-live/dist/latest.apk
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
