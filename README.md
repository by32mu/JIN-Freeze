# 凚（Jin）

集百家之长，合凚之美  
做最人性化的应用管控工具

## 使用须知

> 包名：`com.jin.freeze`　最低系统：Android 7.0（minSdk 24）　目标：Android 14（targetSdk 34）

- 使用先知：需 Root、Shizuku、Dhizuku授权；
- 使用声明：凚不收集任何数据，仅在点击检查更新时访问 GitHub，其余时间离线运行，项目已开源；

## 功能

### 基本操作

- 执行模式：极客/普通功能模式、冻结与暂停方式、授权模式切换；
- 标签即分组：可新建、重命名、隐藏、排序；长按列表顶部标签可重命名、排序；
- 默认页：可设每次打开显示的标签；未设时沿用上次停留的标签；
- 手势功能：长按底栏空白处打开快面板，长按空白处滑动可左右切换标签、上滑进全屏、下滑回半屏；
- 半屏调节：开启后拖动顶部小白条调整高度，外侧透明度滑块实时生效、状态栏与下方统一压暗无横缝；未展开面板高度在「界面调节」组内调整；
- 启动动画：半屏启动移植 IceBox 动画链路（蓝色欢迎卡→面板叠入→淡出），不再闪白透黑；飘落雪花使用凚自有 logo；
- 底部按钮：点击按当前列表冻结、暂停或隐藏，长按弹出解冻选项；默认仅处理当前列表，关闭后处理全部；
- 两种形态：半屏与全屏列表，随时切换；
- 长按桌面图标：快速打开半屏、一键冻结、一键解冻；

### 保护与关联

- 白名单：名单内应用不会被冻结或隐藏；长按桌面图标与快捷方式的一键冻结不受此限；
- 冻结保护：充电中、有通知时不冻结；
- 关联应用：打开主应用静默解冻副应用，冻结主应用也冻结副应用，可关联多个副应用；
- 隐藏最近任务：不在最近任务卡片中显示凚；
- 隐藏应用：Root、Dhizuku、Shizuku(root) 支持，仍可在列表取消隐藏；
- 隐私保护：进入凚需验证，可设 0-5 分钟免验证，快捷方式免验证；

### 自动化

- Shizuku/RootFlash/特权：划卡/锁屏/回后台定时/定时冻结/自动冻结/暂停/定时任务且ROOT支持同步隐藏；
- 即停 Lite（Beta）：只冻结列表内已解冻且处于后台的应用，再次进入不重载；
- 桌面图标常显：冻结后图标不消失、可直接打开；重启后消失，解冻再冻结可恢复；
- 置灰图标静默打开：暂停后点桌面置灰图标直接打开，回后台不再暂停；
- 网页免解链启动：网页可直接唤起冻结应用，可设回冻时间；
- 无感跳转：勾选后别的应用可直接跳转冻结应用（Shizuku / RootFlash，全冻结应用免勾选），可设回冻时间；
- 免解中转：发送/分享时选择「凚·免解中转」可免解跳转列表内冻结应用（Shizuku / RootFlash），可设回冻时间；
- 快捷方式免解打开：经凚创建的快捷方式无需解冻即可打开；
- 消除启动白底：全屏透明度调节后冷启动白底消失，半屏打开动画同步优化；

### 小工具

- 快面板：自由添加项目，一眼掌握数据状态；
- 正在运行：查看各应用运存与 CPU 占用；
- 耗电审计：查看本次开机应用的唤醒次数与唤醒后工作时长；
- 设备电量数据：可加入快面板，显示温度、电压、功率、当前容量、满充估算，另外，循环次数仅支持 Root；
- 应用管理：长按图标进入，可创建快捷方式到桌面或磁贴、查签名、看目录关联、提取安装包、组件、管理权限；
- 安装工具：其他应用打开时选凚，可静默安装 apk1、apks；
- 自身快捷：在设置页-快捷方式管理添加到桌面或磁贴，含一键压制解禁、白名单开关、隐藏开关、压制并锁屏、解禁并锁屏、打开半屏列表；
- 设置页搜索：右上角放大镜就地展开输入框，递归穿透设置树，整行命中整行恢复；
- 选择应用全选/反选：添加白名单/隐藏/关联时右上角一键全选或反选；

### 个性化

- 主题皮肤、透明度、图标个数与大小、隐藏半屏状态栏、去掉提示 toast 等；
- 冻结图标样式：全彩、全灰、左灰右彩等八种半灰半彩；
- 列表图标：可选桌面当前图标或 APK 原图标；

### 其他

- 备份恢复：可单独恢复桌面图标、白名单、关联应用、列表、配置；
- 诊断包：长按关于凚 logo 导出本地，发给开发者用于排查与修复；

## 截图

| 半屏列表 | 全屏列表 |
| :---: | :---: |
| <img src="docs/screenshots/01-half-new.jpg" width="240" /> | <img src="docs/screenshots/02-full-new.jpg" width="240" /> |

| 设置页 | 自定义壁纸 |
| :---: | :---: |
| <img src="docs/screenshots/03-settings-new.jpg" width="240" /> | <img src="docs/screenshots/04-wallpaper-new.jpg" width="240" /> |

| 快面板 | 菜单页 |
| :---: | :---: |
| <img src="docs/screenshots/05-quick-panel-new.jpg" width="240" /> | <img src="docs/screenshots/06-menu.jpg" width="240" /> |

## 权限说明

| 权限 | 用途 |
| --- | --- |
| `QUERY_ALL_PACKAGES` | 列出本机全部应用，供加入冻结名单 |
| `VIBRATE` | 长按、排序等操作的震动反馈 |
| `REORDER_TASKS` | 列表与前台任务切换 |
| `MANAGE_EXTERNAL_STORAGE` | 读写 `Download/凚/备份` 下的备份文件 |
| `WRITE_EXTERNAL_STORAGE`（≤ Android 9） | 同上 |
| `com.android.launcher.permission.INSTALL_SHORTCUT`（≤ Android 7.1） | 旧桌面安装快捷方式 |

冻结 / 解冻本身不申请任何危险权限，全部通过 Root、Shizuku 或 Dhizuku 通道执行系统命令。

## 编译

环境：JDK 17、Android SDK（compileSdk 35）、Gradle 8.9。

```bash
# 调试版
./gradlew assembleDebug

# 发布版（R8 混淆 + 资源收缩）
./gradlew assembleRelease
```

Windows 下用 `gradlew.bat`。工程根目录的 `gradle.properties` 已关闭 AGP 的非 ASCII 路径检查，可放在中文路径下。

### 签名

`app/build.gradle` 的 release 构建默认使用 `signingConfigs.debug`，方便直接出包自测。
正式对外分发时请换成自己的签名：

```groovy
android {
    signingConfigs {
        release {
            storeFile file(System.getenv("JIN_KEYSTORE") ?: "release.jks")
            storePassword System.getenv("JIN_STORE_PASS")
            keyAlias System.getenv("JIN_KEY_ALIAS")
            keyPassword System.getenv("JIN_KEY_PASS")
        }
    }
    buildTypes {
        release { signingConfig signingConfigs.release }
    }
}
```

`*.jks` / `keystore.properties` / `local.properties` 已在 `.gitignore` 中排除。

## 目录结构

```
app/src/main/
├── java/com/jin/freeze/
│   ├── core/     # 权限通道、冻结/暂停/隐藏、备份、壁纸、拼音检索
│   ├── lite/     # Shizuku UserService（在 shell 进程里代执行 pm）
│   ├── ui/       # 半屏面板、全屏列表、设置页、长按选项框
│   └── xposed/   # LSPosed 模块：划卡冻结、锁屏冻结、灰色图标启动
├── aidl/         # IJinLite：主应用与 Shizuku 服务的跨进程接口
├── resources/META-INF/xposed/   # 模块元数据（module.prop / java_init.list / scope.list）
└── res/
framework-stubs/  # 编译期用的隐藏 API 桩（TaskStackListener），不打包进 APK
```

## 第三方依赖

见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。`app/libs` 下的 jar 会随仓库一起提供，以保证克隆后可直接编译。

## 致谢与借鉴

部分实现参考：

- 雹
- 冰箱
- 黑白门
- Thanox
- 冻结管家@km_lj
- 极简冰箱@C_AJMD_W

## 免责声明

本项目会修改应用状态（冻结/ 暂停 / 隐藏），存在导致系统异常或数据丢失的风险。 请自行评估后使用，作者不对任何直接或间接损失负责。

## 许可证

Copyright (C) 2026 酷安@大火

本项目以 [GNU General Public License v3.0](LICENSE) 发布。
