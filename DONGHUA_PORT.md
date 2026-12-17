# 凚 2.10.63-donghua（隔离移植版）说明

## 一句话

把 **IceBox 3.30.14 M（com.catchingnow.icebox / versionCode 159437413）** 的启动动画链路，隔离移植到凚的半屏面板；版本号 `2.10.63-donghua`（versionCode 301）；**2.10.62 会话原目录未改动**，随时可整体丢弃或关开关回退。

## 隔离边界

- 原始会话工作目录（**未改动任何字节**）：`C:\Users\Administrator\AppData\Local\Temp\jinwork`
- 本次移植工作副本：`C:\Users\Administrator\AppData\Local\Temp\jinwork_donghua`（另外归档到 `version_history\2026-12-17-v301-2.10.63-donghua测试版`）
- 新逻辑全部在独立包 `com.jin.freeze.ui.donghua`，旧文件只加**带 `DonghuaConfig.ENABLED` 判断的入口钩子**
- 一键回退：`DonghuaConfig.ENABLED = false` → 所有钩子直接 return，回到 2.10.62 旧版 `panel_intro_scrim` 黑遮罩 / `closeWithIntro` / 原模糊滑块逻辑；无残留状态。

## IceBox 3.30.14 M 启动链路 → 凚 对照

| # | IceBox 原始逻辑 | 凚 donghua 实现 |
|---|---|---|
| 1 | `MainActivityTheme`：`windowIsTranslucent=true`、透明底、`windowDisablePreview=true`、`backgroundDimEnabled=true`、dim 0.36 | 沿用凚 `Theme.Jin.Panel`（已是透明半屏窗）；`LaunchActivity` 入口壳在 donghua 半屏模式下改成**全透明无遮罩**，不再先盖一层 `launch_scrim` |
| 2 | `L.m.onCreate`：`overridePendingTransition(swipe_in_main, swipe_out_main)`，整窗 `75%p→0`、`decelerate`、`config_shortAnimTime`（约 200ms）；退出 `0→-75%p`、`accelerate` | `DonghuaLaunch.playIntro()` → `playWindowSlide()`：透明窗内平移 `DecorView`：`+0.75×屏高 → 0`、同时长、`DecelerateInterpolator`；关闭反向 `0 → +0.75×屏高`、`AccelerateInterpolator`。<br>**原因**：实测 HyperOS/Android 17 在 `NEW_TASK+CLEAR_TASK` 路径下不播 `overridePendingTransition`（录像第 24/25 帧间面板直接出现在最终位置 top=1660px），改用窗内位移保证每台 ROM 都看得到同款节奏（参数与 `swipe_in_main.xml` 一致） |
| 3 | `L.j.onStart`：`FLAG_DIM_BEHIND`；API31+ `setBackgroundBlurRadius(16dp)` + `blurBehindRadius=16dp` + `dimAmount=0.2`；低版本 `dimAmount=0.36` | `DonghuaLaunch.applyBackdrop()`：`panel_scrim` 涂黑 alpha=0.2（API31+）或 0.36（低版本）；窗口加 `FLAG_BLUR_BEHIND`、`setBlurBehindRadius(16dp)`、`setBackgroundBlurRadius(16dp)`。保留 2.10.62 的 `AppLock.hasCover` 与 `blurPausedForUnlock`（熄屏解锁过渡期）保护，并缓存上次下发半径避免重复触发系统模糊重放 |
| 4 | `L.t.onResume`：`K0().setTranslationY(screenHeight * 0.35f)` → 列表顶部落在屏幕 35% 处（下方 65% 为列表，上方 35% 为半屏外遮蔽罩） | 凚面板本身已有用户可调高度（默认约半屏），**不改面板高度与拖动习惯**；遮蔽罩区域就是面板上方的 `panel_scrim` + 窗口模糊层 |
| 5 | `L.m.N0 / Q0`：`onCreate` 后延迟 `800ms` inflate `snowflake_background_stub`，`snowflakeAlpha=0.15`、`snowflakeCount=2`、alpha 0；随后 `animate().alpha(1f).start()`；`SnowflakeBackgroundView`：20s 一圈、LinearEasing、Restart；`size=(rand*2.5+1)*60dp` 等完整公式 | 新 View `DonghuaSnowflakeView`（Canvas + Bitmap，不引 Compose）：<br>`onSetupPanel()` 里 `scheduleReveal(800)` → 到点显示、20s 无限线性循环、视图 alpha 0→1；逐帧公式与原 `SnowflakeBackgroundKt` 一一对应：`t=(progress+startOffset)%1`、`c2=(initialY+t)%3`、`x=initialX+sin(c2*3+phaseX)*amplitudeX`、`y=c2-1`、`rotation=t*360*rotationSpeed`、淡入 `(t/0.2)²` / 淡出 `1-(t-0.8)/0.2`、位移 `x*1000-size/2` / `y*1000-size/2` |
| 6 | 飘落物：IceBox 白色雪花矢量 `ic_snowflake_white_medium_huge` | **按用户 2026-12-17 要求改为凚自己的 logo**：`R.drawable.ic_launcher`（实测在 API31+ 取到自适应图标的雪花标志，画出来就是凚的六瓣雪花 logo，颜色 `#EAF6FF/#BFE2FF`）；`SNOWFLAKE_ALPHA=0.15` 保持冰箱同款通透度 |
| 7 | `L.n.m()` 锁屏面板解锁动画：锁屏 alpha→0 & Y=-12% 屏高 440ms Decelerate；content alpha→1 & Y→0 520ms；mbs_background 300ms；失败 shake 480ms | **未移植**：凚已有自己的 `AppLock` 锁罩/验证流程，强行叠加会冲突；如需可另开开关移植 |
| 8 | `MainListFragmentView` 下拉关闭：阈值 `0.35×屏高`；240ms `LinearOutSlowInInterpolator`；超过阈值 `moveTaskToBack` | **未移植**：凚面板已有自己的拖动/关闭手势，本次只替换启动/收起过渡与遮蔽罩；保留 2.10.62 的关闭入口，仅把 `closeWithIntro` 的压黑换成整窗下滑 |
| 9 | 单 Activity `singleTask` 暖启动 | `onNewIntent` 时 `playIntro(true)` 同样执行 `+0.75屏高→0` 整窗上滑，保证第 N 次拉起与首次一致 |

## 改动文件清单（全部在隔离副本内）

**新增：**

- `app/src/main/java/com/jin/freeze/ui/donghua/DonghuaConfig.java`：总开关、时间/透明度/模糊/比例常量
- `app/src/main/java/com/jin/freeze/ui/donghua/DonghuaLaunch.java`：窗口滑入/收起、模糊与压暗、生命周期、800ms 雪花调度
- `app/src/main/java/com/jin/freeze/ui/donghua/DonghuaSnowflakeView.java`：纯 View 飘落物（凚 logo），公式逐行对应 IceBox Compose 源码
- `donghua_port/reference/`：IceBox 3.30.14 M 反编译参考片段（雪花 Compose 源码、数据类、雪花布局、swipe_in/out XML），便于核对

**改动（每处都有 `DonghuaConfig.ENABLED` 守卫，仅少量钩子）：**

1. `app/build.gradle`：`versionCode 301`、`versionName "2.10.63-donghua"`
2. `res/layout/activity_freeze_list_panel.xml`：在 `panel_intro_scrim` 之后、`panel` 之前插入全屏 `DonghuaSnowflakeView`（id `donghua_snowflake`，`visibility=invisible`、`alpha=0`、不 clickable）
3. `FreezeListActivity.java`
   - `onCreate`：`playIntro()` → `playIntro(false)`（冷启动）
   - `setupPanel()` 末尾：`DonghuaLaunch.onSetupPanel(this)`（挂 800ms 雪花）
   - `applyBackdropStrength()`：`AppLock.hasCover` 之后接 `DonghuaLaunch.applyBackdrop(this, blurPausedForUnlock)`
   - `onNewIntent`：`playIntro()` → `playIntro(true)`（暖启动补播）
   - `playIntro(boolean replay)`：开头 if donghua → `DonghuaLaunch.playIntro(this, replay); return;`
   - `closeWithIntro(Runnable)`：开头 if donghua → `DonghuaLaunch.close(this, finishAction); return;`
   - `onResume / onPause / onDestroy`：对应 `onResume / onPause / onDestroy` 雪花续播、暂停、释放
4. `LaunchActivity.java`：donghua 且半屏模式时 `applyEntryTransparent()` 替代 `applyEntryScrim()`（入口壳不再盖半透明底，桌面直接作为“上一页”）；`leaveAndForget` 保持 `overridePendingTransition(0,0)` 不叠加系统窗口过渡

## 回退方式

1. **软回退（保留代码，只关效果）**：把 `DonghuaConfig.ENABLED` 改成 `false`，重新打包；所有钩子 return，恢复 2.10.62 旧逻辑（旧 `playIntro` 黑遮罩、旧 `closeWithIntro`、旧 `backdrop_blur` 滑块与 5.6dp 模糊）。
2. **硬回退（整体放弃）**：删除隔离副本 `jinwork_donghua` / 归档目录；2.10.62 原工作目录与 `version_history\2026-12-16-v300-2.10.62正式版` 完全没动。
3. **设备回退**：卸载 2.10.63-donghua，安装 `version_history\2026-12-16-v300-2.10.62正式版\凚-2.10.62-vc300.apk`（同签名，数据保留）。

## 构建与验证记录

- 构建：`gradlew.bat --offline assembleRelease`，`BUILD SUCCESSFUL`，产物 `app\build\outputs\apk\release\app-release.apk`（约 2.5MB），`aapt dump badging`：`versionCode='301' versionName='2.10.63-donghua'`。
- 设备（90da6fe，1280×2772，density 520，HyperOS/Android 17）：
  - 已安装 vc301 成功，能正常冷启动进入半屏面板；录屏抽帧确认：**外侧遮蔽罩为 16dp 模糊 + dim 0.2，顶部出现 2 片按冰箱轨迹飘落的凚 logo，800ms 后淡入**；雪花不挡点击（落在 `panel_scrim` 上方、`panel` 下方，非 clickable）。
  - 首次录屏发现系统 `overridePendingTransition` 未播放（面板首帧即最终位置），已改为 `DecorView` 窗内位移（同 75%、~200ms、decelerate）；**改完后的最新 APK 已编译，但设备在复测前断开，窗内上滑这一段尚未在真机录屏复核**。设备回来后可直接装包验证：上滑时整窗（遮罩+面板）从底部 75% 升起，约 200ms 到位；返回/点遮罩时整窗下滑 200ms 再结束。
## 2026-12-17 第二版：按冰箱真机录屏重做启动动画（第一版窗内上滑作废）

用户上传两段真机录屏对比：
- 凚第一版：桌面图标放大后出现**白色圆角空白占位卡（左上角灰圈）**→ 灰白大卡 → 半屏面板，没有冰箱的蓝色欢迎卡；
- 冰箱 3.30.14 M：图标放大 → **#3174B7 蓝底欢迎卡**（右上角 0.4 透明度 6 片飘雪、底部「欢迎使用冰箱 Ice Box / 一键冻结不常用的 App / 有效防止后台运行，省电省流量」，顶部中央淡出的是系统图标）→ 欢迎卡展开成整窗圆角卡，半屏列表直接叠在下方 65% 区域（列表一开始就在最终位置）→ 上半蓝色底板约 230ms 淡出露出模糊桌面，列表不滑动。

据此判断并修正：
1. **废弃第一版 DecorView 整窗上滑**（`playIntro(false)` 的 `+0.75×屏高 → 0` 是冰箱旧版 `swipe_in_main` 的静态分析结论，Android 17/HyperOS 上实际被系统启动卡与欢迎 Splash 取代，也导致白板/灰块）；`DonghuaLaunch.playIntro` 现在只把 `translationY` 归零，并在冷启动注册一次 `OnDrawListener`，面板首帧真正上屏后回调欢迎 Splash 淡出。暖启动 `replay=true` 不再补播上滑。
2. 新增 `DonghuaSplashActivity`（对应冰箱 `SplashScreen2Activity`）：
   - 入口 `LaunchActivity` 在 donghua 半屏模式下先把入口壳窗口铺成同款蓝底，然后以 `NEW_TASK|CLEAR_TASK` 启动 `DonghuaSplashActivity`（默认 taskAffinity，与 `FreezePanelActivity` 同 task），并 `finishAndRemoveTask` 清掉 `.entry` 壳任务；
   - `DonghuaSplashActivity` 使用新主题 `Theme.Jin.DonghuaSplash`（半透明窗口 + 蓝色 `windowBackground` / `windowSplashScreenBackground`，白底占位不再出现），首帧即 `DonghuaSplashView`：整屏蓝底 + `DonghuaSnowflakeView(6 片, 0.4)` 凚 logo 飘落 + 底部「欢迎使用凚」/「一键冻结不常用的 App / 有效防止后台运行，省电省流量」；
   - 停留 `SPLASH_HOLD_MS=240ms` 后启动 `FreezePanelActivity`（沿用原 `EXTRA_CHECK_PRIV`、`EXTRA_PLAY_INTRO` 参数，`overridePendingTransition(0,0)`，singleTask 同 task 叠在 Splash 之上）；
   - 面板首帧回调后，Splash 窗口底板置透明、根视图 alpha 1→0 淡出 `SPLASH_FADE_MS=230ms`（Decelerate），露出上层半屏面板和顶部被面板窗口 16dp 模糊 + 20% 压暗的桌面，然后 `finish()`；另有 1200ms 兜底避免面板异常时卡住。
3. `DonghuaSnowflakeView` 增加可配置片数/透明度构造与 `setAutoStart(true)`（Splash 背景 6 片 / 0.4、挂窗即飘；面板内仍沿用 2 片 / 0.15 + 800ms 延迟淡入）。
4. `colors.xml` 新增 `donghua_splash_blue=#3174B7`；`themes.xml` 新增 `Theme.Jin.DonghuaSplash`；`AndroidManifest.xml` 注册 `.ui.donghua.DonghuaSplashActivity`。
5. 版本号不变：`versionName 2.10.63-donghua`、`versionCode 301`；未改 2.10.62 原工作目录 `jinwork`。

> 说明：本次环境未连接真机（`adb devices` 为空），最新 APK 已编译但未能真机录屏复测；装到设备后若蓝色停留过长/过短，可调 `DonghuaConfig.SPLASH_HOLD_MS`，淡出快慢调 `SPLASH_FADE_MS`。

---

## 2026-12-17 第三版更新（对照冰箱录屏修正第二版的 4 个明显差距）

> 版本仍为 `2.10.63-donghua` / `versionCode 301`；APK 与隔离源码包已用第三版覆盖（同名文件）。

用户真机安装第二版后录屏反馈“差的更远了”。逐帧对比冰箱录屏（`f_022~f_041`）与第二版录屏（`f_019~f_039`）定位到：

1. **雪花 logo 出现深色圆角方斑**：`DonghuaSnowflakeView` 之前取 `R.drawable.ic_launcher`（8.0 回退图标，带深蓝渐变圆角底板），放大后整块深色底板叠成大片污块。第三版改用 **`R.drawable.ic_launcher_foreground`（透明底纯凚雪花线条）**，并按 108dp 自适应画布的 30..78 安全区裁切放大 108/48 倍，让可见雪花尺寸回到冰箱同款 60~210dp，不再有背景块。
2. **顶部蓝色被面板压成暗蓝灰**：冰箱在蓝色欢迎卡存在期间（`f_031/f_034/f_036`）顶部仍是原始亮蓝 `RGB(47,114,181)`，直到 `f_039` 蓝色淡出才进入压暗的模糊桌面；第二版因 `panel_scrim` 20% 黑罩直接盖在蓝色 Splash 上，顶部变成 `RGB(38,91,146)`。第三版在冷启动且欢迎 Splash 等待中时先令 `panel_scrim` alpha=0，等面板首帧、Splash 开始 230ms 淡出时同步把 `panel_scrim` 淡入到 1，蓝色阶段保持亮蓝。
3. **面板出现太晚、丢了圆角卡展开**：第二版强制 `SPLASH_HOLD_MS=240ms`，系统启动卡已经展开完，面板才以直角全屏突兀叠上来；冰箱是在蓝卡文字出现后（`f_024`）立刻把列表叠进仍在展开的圆角卡内（`f_026`）。第三版把 `SPLASH_HOLD_MS` 改为 32ms，并在 `DonghuaSplashActivity` 用 `OnDrawListener` 等蓝底画出首帧后再拉起面板（另留 400ms 兜底），让系统“图标→圆角卡展开”的启动动画仍绑定蓝底 Splash，面板在展开途中就叠上来。
4. **副标题在卡展开中段被裁**：随面板提前叠入，蓝色文字阶段大幅缩短；文案与底部 32dp 留白不变。

改动文件仅：`DonghuaSnowflakeView.java`、`DonghuaSplashActivity.java`、`DonghuaLaunch.java`、`DonghuaConfig.java`（均在隔离副本 `jinwork_donghua`）。回退方式不变。

## 2026-12-17 第三版修复（闪退兜底）

用户反馈第三版安装后闪退/打不开，重点加固两处最可能原因：
1. `DonghuaSnowflakeView` 改用独立裁切好的 `ic_donghua_logo.xml`（48x48 viewport，无负 bounds、无大倍率 VectorDrawable 绘制），并给位图创建/绘制与 `drawFlake` 全部加 `try/catch`，飘落物异常最多不显示、不再拖垮宿主。
2. `DonghuaSplashActivity` 不在 `onDraw` 分发过程中直接 `removeOnDrawListener`，改为 `post` 到下一消息再移除并启动面板；首帧触发仍保留，另有 400ms 兜底。
3. 版本号保持 `2.10.63-donghua` / vc301，隔离目录与回退方式不变。

## 2026-12-17 状态栏横缝修复

用户录屏（12:15）确认第三版已能打开；指出顶部状态栏那一条与下面不一致。
原因：面板内容区从状态栏下方开始，`panel_scrim` 遮不到状态栏区域；在 DecorView 顶部补一条与 `panel_scrim` 同色、同状态栏高度（含挖孔）的遮罩 `donghua_status_scrim`，并与 `panel_scrim` 同步 alpha（蓝色欢迎阶段一起透明、Splash 淡出时一起 230ms 淡入），状态栏区域与下方统一为同一层模糊+20% 压暗。

## 2026-12-17 外侧透明度滑块恢复

用户反馈“现在无法在半屏调整半屏外的遮蔽罩透明度”。原因：donghua 分支的 `DonghuaLaunch.applyBackdrop` 固定使用 16dp + 20%/36%，绕过了 `backdrop_blur` 滑块。
修复：`FreezeListActivity.applyBackdropStrength` 在 donghua 分支先按 `KEY_BLUR` 档位计算 `panelScrimColor()`（0x33 × 档位）与模糊半径（28dp × 档位），传给新的 `DonghuaLaunch.applyBackdrop(activity, pauseBlur, dimColor, radiusPx)`；`panel_scrim` 与顶部状态栏遮罩 `donghua_status_scrim` 同步使用同一 dimColor，滑块拖动实时更新压暗和模糊。

# 2026-12-17 归档 2.10.63 正式版：versionName="2.10.63" / versionCode 301；半屏外侧透明度默认 80%（KEY_BLUR 默认 20）。

