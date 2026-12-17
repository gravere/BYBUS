# Android 设备适配

BYBUS 面向 Android 手机和平板。设备条件、游戏安装包与实际运行功能分别检查，
是否可启动由系统和游戏的实际条件决定。

## 设备条件

| 项目 | 条件 |
| --- | --- |
| 系统 | Android 8.0 及以上（API 26+） |
| 架构 | 64 位 ARM 系统与进程（arm64-v8a） |
| 内存页 | 4 KB 或 16 KB，按设备实际页大小检查原生库加载条件 |
| 游戏 | 「跟随系统」需安装官方《边狱巴士》。「独立副本」可直接导入官方游戏包。两种方式均需通过签名和原生库检查 |

32 位系统、x86、Android 8.0 以下及未识别的内存页大小不在支持范围内。
相机、蓝牙、定位、麦克风、电话与 Wi-Fi 硬件为可选，手机和平板使用同一套基础检查。

## 游戏兼容性

BYBUS 核对官方签名、拆分安装包和本机原生库加载条件。游戏版本变化后重新读取安装信息。通过准备检查后，游戏会自行判断当前环境能否运行。

## Google 账号与 16 KB 设备

Google 登录使用 BYBUS 容器内的独立账号环境。内置 Google 组件的部分 ARM64
原生库未满足 16 KB 对齐，16 KB 设备上的 Google 登录和付款兼容性尚未确认；
通过基础设备检查不代表这些功能可用。

## 窗口与布局

竖屏和正方形窗口使用单列。横屏在宽度和字体缩放满足可读空间时使用双列，
分屏按应用实际可用窗口调整。布局不依赖具体手机或平板型号。

## 运行与反馈

启动检查用于确认已知条件，不代表所有厂商 ROM、游戏页面、登录和付款流程均已
实测。可在应用内查看兼容报告和运行状态。遇到问题时，请先通过「设置与工具 → 导出诊断」保存 ZIP。
提交 Bug 时须附上诊断包，说明出错步骤和现象。附件公开可见，请先检查隐私。

各次发行的具体验证范围见 [Release 说明](https://github.com/gravere/BYBUS/releases)。

依据：[Android 页大小指南](https://developer.android.com/guide/practices/page-sizes)。

## ARM64 native entry publication

An inline hook changes one aligned instruction through a nearby immutable relay;
the function tail stays intact for threads already inside a system call. Keep
both explicit BTI and PACIASP/PACIBSP landing instructions at the public entry.
For a preserved PAC entry, the relay authenticates the incoming link register
before entering the replacement, and the original-function trampoline replays
the matching signing instruction. Preserve the mapping's actual BTI/MTE flags.

A caller-supplied trampoline must be close enough for a direct return to the
original function body. Reject an out-of-range buffer before publishing a hook.
`scripts/native-hook-pac-tests.cpp` exercises protected and unprotected PAC A/B,
BTI plus PAC, BTI-only, caller buffers, platform `dlsym`, and a thread returning
from an in-flight system call. Run it on ARM hardware with BTI enabled; emulator
startup alone does not exercise the protected landing-instruction contract.

Hook placement reads the kernel's current mappings through two fixed self paths,
not the guest-facing redirected maps. BTI/MTE protection is still read afresh
for each modified mapping. Relay pages reserve disjoint 128-byte slots and never
rewrite a published slot; unsupported writable permissions fail safely.

For Android's loaded `libdl.so`, the lifecycle boundary can use its verified
`__loader_dlsym` import. The slot is found through bounded ELF dynamic metadata,
checked against the linker, and replaced atomically while preserving the caller
argument and original symbol results/errors. Unsupported layouts retain the
checked inline path. This does not change game initialization order or resource
paths. Mapping isolation and import contracts are covered by
`native-hook-mapping-tests.cpp` and `native-loader-import-tests.cpp`.

Do not require `dladdr(__loader_dlsym)` to return a linker filename. Bionic's
synthetic loader record can omit its mapping base/size even when the import is
valid. Resolve the exact import and verify its target lies in an executable
segment of the kernel-provided `AT_BASE` interpreter; retain the strict loaded
linker check for native bridges. This path requires no nearby executable relay.
The import regression must use the same ownership gate as production and also
run after the production IO hooks. A slot-only replacement test misses rejected
initialization. Lifecycle failures publish `hooks_failed` plus the failed stage,
rather than leaving the receipt indefinitely at `index_loaded`.

Android 10 may map system-library text as execute-only. ELF symbol ownership
requires an executable segment, not a readable one. Before inspecting inline
instructions, temporarily add read permission to that exact mapping, then restore
its original flags on success and refusal. Header/data reads still require readable
segments. `native-hook-xom-tests.cpp` covers execute-only installation, failure
restoration, landing instructions, function tails and adjacent page permissions;
software fixtures do not establish compatibility with every vendor firmware.

For the Android 10 container startup path (#125), Bionic's renameat, renameat2
and execve entry preflight first copies a bounded instruction window and only
classifies that snapshot. Executable pages regain their previous flags before
the snapshot is used. Bulk exec discovery requires the actual live mapping to
be readable, and never changes a segment's permissions to scan it. The report
showed repeated microG access violations during startup; a tombstone was not
available to identify the exact native frame on that device.
