# Y700 多风格动态主题与巧思转场引擎 — 工作区协作约定

> **开工必读**：接手本项目时，先依次阅读本文件、`handoff.md` 与 `docs/PLAN.md`。默认使用简体中文，结论先行。

## 1. 当前进度与接续起点（2026-12-29）
- **已完成并通过全量真机验收（阶段 1 全里程碑 M0–M6，插电 60% 停充 + 物理拔电 `0fps` 均已实测）**：
  - **阶段 1A（M0–M2，检查点 A）**：项目骨架、公开仓安全门禁、5 套外置 JSON 主题包（含本地 `.gitignore` 隔离的 9 张 `3040×1904` 真人画师原画）、3 套状态机 Profile、双端同源 GLSL ES 3.00（7 公共库 + 5 场景 + 7 因果转场，全部片元着色器显式声明 `precision highp int;` 适配 Adreno 750）、`127.0.0.1:47700` 回环桥与单元测试，以及 WebGL2 可交互预览台（`http://127.0.0.1:47700/preview/`，`?selftest=1` 24/24 通过）。
  - **阶段 1B（M3–M4，签名 APK 交付）**：Android 原生零 AndroidX `WallpaperService` 工程与 4 组 JVM 单测、公开仓 `dunix0g/y700-live-theme` 与 GitHub Actions 全绿签名构建（`v1.0.1` Run `52682455294`：`test` + `lintDebug` + `assembleRelease` + `apksigner` v2 通过），签名 APK 落盘 `dist/latest.apk` 并支持通过 `y700-ctl apk-install y700-live/dist/latest.apk` 热升级。
  - **阶段 1C（M5–M6，真机全量验收与归档）**：已执行 `y700-ctl wp-switch off` 停用旧静态轮换并在 `y700-beautify/TOOLING.md` 追加非破坏性演进注记；真机实测 60% 停充保护（`AC powered: true, status: 4 NOT_CHARGING, level: 59%`）下 `60.0 FPS` 满帧、物理拔电后 `0 FPS` 静态保电（整分仅 `:00` 绘 1 帧，非整分 41 秒增量 `0`，HUD 显示 `BAT 59% · ECO // STATIC · 0FPS`）、前台遮挡 `0 FPS` 挂起、9 张原画 SHA-256 增量同步、画廊/像素天台/暗夜波谱实拍验收，以及已获机主授权切换至 `ztool-reload-ui launcher-icons`（`4.5s` 去抖）。
- **后续可选方向**：阶段 2（桌面画布控件联动）与阶段 3（私人补充图标包）。

## 2. 已获机主明确确认的架构决策（新会话沿用，无需重复确认）
1. **公开仓库与 CI 构建**：新建 **GitHub 公开仓库 `dunix0g/y700-live-theme`**（MIT 许可证，容器内 `gh` 已登录账号 `dunix0g`，具备 `repo` 与 `workflow` 权限），采用 GitHub Actions 构建签名 Release APK。
2. **安装与壁纸激活**：CI 构建产物下载至 `dist/latest.apk`，通过容器回环桥暴露 `http://127.0.0.1:47700/apk/latest.apk`，由机主用文件管理器点击安装并在系统动态壁纸选择器中首次确认激活。
3. **回环桥与图标重着色联动**：`bin/y700-live-bridge`（`tools/bridge.py`）常驻监听 **`127.0.0.1:47700`**（严禁监听 `0.0.0.0`），负责：
   - 合并只读分发 `packs/` 与 `packs-private/`（含 9 张真人画师原画）；
   - 接收转场完成事件 `POST /events`，经 `4.5s` 去抖（等待 `ColorBlendr` 莫奈叠加层就绪）、同色跳过、冷却限频（手动 `120s` / 自动 `600s`）及 `y700-ctl app-focus` 前台游戏保护后，调用固定命令 `y700-ctl ztool-reload-ui launcher-icons` 清理 `app_icons.db` 缓存并重载 `com.zui.launcher` 刷新 `Arcticons Material You` 图标（不重启系统；已获机主明确授权）。
4. **像素剧场强制规范**：100% 原创程序化天台着色器，横屏 `380×238` / 竖屏 `238×380` 逻辑 FBO + 强制 **`GL_NEAREST` 整数 8 倍放大**（精确 `3040×1904` / `1904×3040`，严禁双线性发糊）。
5. **Y700 电源双档硬约束（关键避坑）**：
   - Android 端**必须且只能用 `BatteryManager.EXTRA_PLUGGED != 0` 判定插电**（**严禁用 `BATTERY_STATUS_CHARGING`**，Y700 开启 60% 停充保护后满 60% 会返回 `NOT_CHARGING`）。
   - **已插电**：`60fps` 限帧动效全开（165Hz 屏按 `16.6ms` 节流）；`onVisibilityChanged(false)` 时立刻注销 `Choreographer` 帧回调，不抢前台游戏 GPU。
   - **未插电**：平时严格 **`0fps` 静态保电**（仅分钟跳变或切换时按需绘帧；手动切换支持极短 `420ms` 过渡或单帧落定后立即停帧）。
6. **保留原厂桌面与系统深色模式边界**：
   - 保留原厂 `com.zui.launcher (18.1.0)`，不换第三方桌面，不冲突 ZUXOS 手势与任务栏。
   - 普通 App 无 `MODIFY_DAY_NIGHT_MODE` 权限，阶段 1 通过 `WallpaperColors`（`HINT_SUPPORTS_DARK_THEME` / `HINT_SUPPORTS_DARK_TEXT`）驱动桌面与 `ColorBlendr`，规则 JSON 保留 `system.night_mode` 字段。

## 3. 双端同源着色器铁律
- 所有场景与转场着色器位于 `shaders/`，唯一真源为 `#version 300 es` + `#include "lib/..."`（构建期同步进 `android/app/src/main/assets/`，严禁双份漂移）。
- JSON 中所有 `focus: [fx, fy]` 与 `osc.y` 均采用**屏幕左上角 `(0.0, 0.0)`、右下角 `(1.0, 1.0)`**；渲染器传给 GLSL Uniform 时统一换算为 `vec2(fx, 1.0 - fy)` 与 `1.0 - osc.y`。
- 外部画师图片上传保持**不翻转**（WebGL2 `UNPACK_FLIP_Y_WEBGL = false`，与 Android `GLUtils.texImage2D` 内存行序完全一致），场景着色器内部按 `vec2(artUv.x, 1.0 - artUv.y)` 采样，FBO 之间直接按 `vUv` 采样。

## 4. 公开仓安全与红线
- **严禁入库**：`packs-private/`（版权画师原画）、`dist/`、`state/`、任何 `.keystore`/`.p12`/`.jks`/`.pem`/`.key` 文件。签名库存放于 `~/.config/y700-live/release.p12`（权限 `600`），仅通过 `gh secret set` 写入 Actions Secrets。
- **严禁隐私泄露**：README、代码、日志、提交说明中严禁出现邮箱、私网/Tailscale IP、Token、密钥、设备序列号及其他无关业务项目名。
- **每次提交或推送前必跑三门禁**：
  ```bash
  python3 tools/check_public_safety.py
  python3 tools/validate_packs.py packs packs-private
  python3 -I -B -m unittest discover -s tools/tests -v
  ```
- **宿主静态轮换互斥**：仅在 M5 动态壁纸真机激活后执行 `y700-ctl wp-switch off`；保留 `/sdcard/Pictures/Y700-Themes/` 下的 `00_original_twilight_street.jpg` 与全部备份目录不动。
