# 构建 BYBUS

## 环境

| 工具 | 版本 |
| --- | --- |
| JDK | 17 |
| Android SDK | API 35 |
| Android Build Tools | 35.0.0 |
| Android NDK | 30.0.14904198 |
| Gradle | 8.10.2，由仓库 Wrapper 提供 |
| Python | 3.11 及以上 |

VirtualApp 源码已随仓库保存，无需初始化子模块。当前发行目标为 `arm64-v8a`。

## 获取源码与依赖

```sh
git clone https://github.com/gravere/BYBUS.git
cd BYBUS
python scripts/fetch-build-assets.py
```

依赖脚本下载固定版本的 microG 组件并验证 SHA-256；已有匹配文件会直接复用。

## 本地构建

设置 `JAVA_HOME` 和 `ANDROID_HOME`，使其分别指向 JDK 17 和 Android SDK。也可在根目录 `local.properties` 中设置 `sdk.dir`。

Windows PowerShell：

```powershell
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:Path = "$env:JAVA_HOME/bin;$env:Path"
$env:HOST_OS = 'windows'
$env:HOST_ARCH = 'x86_64'
.\gradlew.bat :app:assembleDebug
```

Linux：

```sh
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew :app:assembleDebug
```

输出文件为 `app/build/outputs/apk/debug/app-debug.apk`。默认调试签名不能覆盖已安装的正式版。

## 局部回归验证

文本接管与生命周期的本地回归用例可单独运行：

```sh
./gradlew :app:testDebugUnitTest --tests '*TranslationIndexCompilerTest' --tests '*DiagnosticExportStateTest' --tests '*DeviceCompatibilityReportTest' --tests '*PendingUiStateTest'
python scripts/extract-runtime-test.py /path/to/temp
c++ -std=c++17 -I/path/to/temp scripts/native-managed-tests.cpp -o /path/to/temp/native-managed-tests
/path/to/temp/native-managed-tests
c++ -std=c++17 -I/path/to/temp scripts/native-material-tests.cpp -o /path/to/temp/native-material-tests
/path/to/temp/native-material-tests
c++ -std=c++17 scripts/native-text-tests.cpp -o /path/to/temp/native-text-tests
/path/to/temp/native-text-tests
c++ -std=c++17 -I/path/to/temp scripts/native-legacy-font-tests.cpp -o /path/to/temp/native-legacy-font-tests
/path/to/temp/native-legacy-font-tests
```

原生用例从当前运行时代码提取翻译、材质与旧字体加载函数，模拟 IL2CPP GC 接口，验证上下文、64 位引用、容量参数、材质共享与释放、字体加载失败和图集匹配边界；它不替代游戏内视觉核对。Windows 可使用 Visual Studio 的 C++ 编译器，并启用 `/std:c++17 /utf-8`。

启动条件和 Google 广播可以分开验证。

```sh
./gradlew :app:testDebugUnitTest --tests '*NativeProfileTest' --tests '*NativeStructureTest' --tests '*RuntimeLaunchStatusTest'
./gradlew :app:testDebugUnitTest --tests '*ReceiverRegistrationCompatTest' --tests '*MicrogAuthUiPolicyTest' --tests '*LimbusAuthenticationCompatTest' --tests '*LimbusBillingBroadcastPolicyTest' --tests '*LimbusBillingUiPolicyTest'
```

原始 ARM64 系统调用桥接还有独立的设备用例：先运行
`python scripts/build-direct-syscall-probe.py`，再构建 `:app:assembleDebug`
和 `:app:assembleDebugAndroidTest`，运行 `DirectSyscallDeviceTest`。
它比较旧桥接与当前桥接的寄存器、返回地址、向量、状态标志及错误返回，
不启动游戏。`AlarmFallbackDeviceTest` 验证缺少精确定时权限时普通重连任务仍可提交给系统；
不符合权限前提的设备会跳过该用例，不能记为已验证。
两者只进入调试包，正式包检查会拒绝包含测试入口或测试原生库的 APK。

## 签名与发行文件

在本地 `signing/keystore.properties` 配置 `storeFile`、`storePassword`、`keyAlias` 和 `keyPassword`，然后运行 `:app:assembleRelease`。覆盖升级必须沿用 BYBUS 的原签名。

正式构建不要传入 `android.injected.build.abi` 等设备调试参数。它们可能让签名后的 APK 带上 `android:testOnly`，导致系统安装器报错 -15。请用系统安装器或 `adb install -r BYBUS-Android.apk` 验收最终文件，勿加允许安装测试包的 `-t`。发布脚本会检查 APK 内的清单，拦截仅供测试或允许调试的构建。

只有发布新 APK 时才需要在 `app/build.gradle.kts` 设置版本；普通源码提交和文档维护不升版。`docs/release-notes.md` 只填写本次更新内容，版本标题、下载地址和附件列表由脚本生成：

```powershell
python scripts/prepare-release.py --apk app/build/outputs/apk/release/app-release.apk --output dist/release --aapt "$env:ANDROID_HOME/build-tools/35.0.0/aapt.exe"
```

脚本检查 APK 的版本、签名与安装器配置，输出 `BYBUS-Android.apk`、`bybus-app-update.json`、`SHA256SUMS.txt` 三个发行文件和可直接粘贴到 GitHub Release 的 `release-notes.md`。带版本号的本地 APK 是同一文件的硬链接，不需要重复上传。

脚本仅从当前已签名 APK 生成通用内容复用描述，嵌入 `bybus-app-update.json`，不依赖旧 APK，也不再逐版本生成 `.delta`。发布前检查签名与完整下载、增量下载两种路径。协议与文件约定见[应用更新与发布](app-updates.md)。

更新器的局部回归：

```sh
./gradlew :app:testDebugUnitTest --tests '*selfupdate.*'
```

`scripts/apk_reuse.py --target current.apk --base previous.apk` 可查看通用描述在不同旧 APK 上的可复用内容与预计下载量，`--base` 可重复传入。该命令不检查 Android 签名，正式发行必须使用 `prepare-release.py`。历史 `apk_delta.py` 仅保留供旧格式回归。
