# SplitScreenOS · 车机强制分屏

给**不支持并排分屏的原厂车机**用的分屏工具：选三个已安装的 App，强制左中右三段铺满屏幕，中间两条细线可拖动调比例。

不需要车机自带分屏能力，不需要 root，不需要 Xposed/系统签名。只依赖一次性开启的本地 adbd。

- 当前版本：`6.2`（versionCode 22）
- 包名：`com.splitscreen.dual`
- 最低系统：Android 8.0（API 26）
- 下载：[SplitScreenOS-latest.apk](dist/SplitScreenOS-latest.apk)

---

## 原理

车机原厂分屏通常走 `LAUNCH_ADJACENT` + 系统白名单，只有声明了 `resizeableActivity` 的 App 才能进分屏，其它 App 会全屏覆盖另一半。但系统里有一条**不看应用声明**的路径：

```sh
am stack resize <stackId> <left> <top> <right> <bottom>
```

它是系统级命令，直接改任务栈的窗口 bounds，任何 App 都会被摆到指定矩形里。

问题在于普通应用没有权限调用它。本项目内嵌了一个极简 **ADB 协议客户端**（`LocalAdb.kt`），连接车机本地的 `adbd`（`127.0.0.1:5555`），以 `shell` 身份执行：

1. `dumpsys activity activities` 查三个 App 各自所在的 `StackId`
2. `am stack resize` 把它们摆成左中右三段（Android 12+ 自动回退到 `am task resize`）
3. `settings put global policy_control immersive.full=<包名>` 只对这三个 App 隐藏状态栏

因此：**只要本地 adbd 可连，任意 App 都能被强制并排**，与车机是否支持分屏无关。

## 一次性前置：开启本地 adbd

车机开启「开发者选项 + USB 调试」，用电脑连上后执行一次：

```sh
adb tcpip 5555
```

- 之后拔掉数据线也能用（`adbd` 会一直监听 5555）。
- **车机重启后失效**，需要重新执行一次；若车机支持「无线调试」，也可直接在车机上开启。
- 若弹出「允许 USB 调试」，勾选「始终允许」。
- 应用顶部状态条会显示检测结果：绿色「本地 ADB 已就绪」/ 橙色「未连到本地 adb」，点它可看开启方法并一键复制命令。

> 首次启动还需在系统弹窗里允许「悬浮窗」权限，否则中间分隔条和右上角按钮不会出现。

## 使用

1. 打开应用，按提示依次选左侧、中间、右侧应用。
2. 点「开始分屏」→ 三个 App 被强制摆成左中右三段。
3. **拖动中间那两条几乎透明的细线**即可调整三段比例，实时生效、不重启应用。
4. 每个窗口**右上角有一个透明 `✕`**，点开菜单：
   - `切换应用`：只替换这一侧，另外两侧不动
   - `全屏显示` / `恢复并排`：该 App 独占整屏，或切回三段并排
   - `退出分屏`：三个窗口还原全屏
5. **按桌面键（HOME）自动退出分屏**，三个任务栈还原全屏，并清除状态栏策略，桌面恢复原样。

## 权限

| 权限 | 用途 | 获取方式 |
|---|---|---|
| `SYSTEM_ALERT_WINDOW` | 分隔线与窗口按钮悬浮层 | 用户授权（首次启动引导） |
| `INTERNET` | 连接本机 `127.0.0.1:5555` 的 adbd | 安装即授予 |

不需要 `WRITE_SECURE_SETTINGS`，也不需要 `force_resizable_activities` / `enable_freeform_support`。

## 构建

依赖 JDK 17 与 Android SDK 35：

```sh
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
echo "sdk.dir=$ANDROID_HOME" > local.properties
gradle :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

## 目录结构

```
app/src/main/java/com/splitscreen/os/
├── MainActivity.kt          # 选应用界面、启动分屏、ADB 状态检测
├── LocalAdb.kt              # 内嵌 ADB 协议客户端（CNXN/OPEN/WRTE/CLSE）
├── AppLauncher.kt           # 启动应用 + am stack resize 摆窗口
├── SplitOverlayService.kt   # 悬浮分隔条、右上角按钮菜单、HOME 还原
├── DividerStrip.kt          # 1px 近乎透明的分隔线
├── apps/InstalledApps.kt    # 已安装应用枚举与启动 Intent
└── util/Ui.kt               # dp/圆角背景等 UI 小工具
```

## 已知限制

- 依赖本地 adbd；车机封禁 5555 或重启后未重新 `adb tcpip 5555` 时只能全屏打开，无法并排。
- `am stack resize` 属于隐藏/内部命令，不同 ROM 行为略有差异，Android 12+ 走 `am task resize` 回退。
- 部分 App 自身会强制全屏（如部分车机导航），被 resize 后可能自行恢复，属应用行为。
- 本工具只调整窗口尺寸，不注入、不修改目标应用。

## 免责声明

仅供个人在自有设备上使用。修改窗口尺寸与全局设置可能影响系统稳定性，请自行评估风险。
