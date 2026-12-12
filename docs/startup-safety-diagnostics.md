# 启动安全提示与首次汉化诊断

启动阶段的安全提示可能在游戏进程退出时一并关闭。原诊断只记录 Intent 的字段名，
不能据此区分具体安全错误；进程收到 SIGKILL 也不能单独证明是哪项检查失败。

- 仅观察由已登记的游戏主进程发往自身 AppSealingAlertDialog 的 controller Intent。
  在转发前提取有明确编号标记的五位错误码、有限类型值和固定原因分类；不保存原始
  提示、reportFile 路径或内容、设备标识及其他 extras。不改变原 Intent、页面或终止行为。
- 结果与本次 launch.request 和调用进程 PID 绑定，写入宿主自己的小型诊断记录。
  运行状态优先显示本次安全提示，避免文本 hook 已加载被误读为游戏已正常运行。
  提取与记录在原 Binder 调用线程中、转发之前完成，但不持有 Activity 调度全局锁。
  仅捕获主进程的首次提示范围保持不变；提示进程的后续自更新不能据此判定已记录。
  通用 Activity 日志不再为了打印字段名解包访客 extras，也不记录完整数据 URI；
  避免日志代码遇到服务进程不认识的 Parcelable 时阻断正常 Activity 请求。
- 完整汉化、启动页汉化、没有索引分别报告。诊断增加启动页索引状态、本次原文
  读取/配对数量和运行时回执；只导出有限状态值与计数，不导出原文或译文内容。
- APK 内五个已核对启动表与下载资源使用相同的逐条配对规则。某表不足 90% 时，
  已证实的记录仍可用于启动页；未配对文本保持原文。完整汉化的 90% 就绪门槛、
  原索引保留策略和未知 Unity 格式拒绝策略不变。
- 启动索引日志明确区分未编译和编译后零条记录；独立资源快照同时报告英语与日语
  目录计数，计数不作为文件配对成功或完整汉化就绪的证明。

上述改动保留短暂提示并修复启动表部分配对被整表丢弃的问题，不代表已确定或修复
某台设备的安全检查失败。真实闪退原因仍需本次错误编号；不得根据系统版本或品牌
推测并关闭检查。测试限于来源约束、日志最小化、启动记录隔离和索引激活边界。

## 原生日志自身不得阻断启动

部分系统的日志实现会在持有 ART 非递归日志锁时读取进程文件，或连接本地日志套接字。
这些路径上的容器回调不能再次调用 Android 日志，否则会在同一线程重新等待日志锁，
导致辅助服务启动超时。文件处理成功、临时文件创建失败、路径缓冲区不足及 readlink
都遵守同一约束；只有明确的 IPv4/IPv6 目标进入网络诊断，并保留原始返回值和 errno。
仅限制日志次数、或只给文件回调加重入标志，无法解决进入回调前就发生的日志锁等待。

`scripts/native-io-logging-tests.cpp` 将生产文件处理代码与非递归日志锁组合测试，
覆盖正常读取、失败路径与本地套接字；网络包装器使用生产源文件提取的完整函数。
这项回归验证日志不会自锁，不等同于游戏的全部设备启动验收。

设置 `ANDROID_SDK_ROOT` 后，运行
`python scripts/build-native-io-logging-tests.py --output <临时编译目录>`。
在自有一次性 Android x86_64 模拟器运行 `io-logging <用例> <可写临时目录>`。
用例为 `/proc/self/cmdline`、`/proc/self/status`、`/proc/self/comm`、`/proc/self/maps`、
`/proc/modules`、`cache_failure`、`forward_overflow`、`reverse_overflow`、
`connect_unix`、`sendto_unix`、`connect_inet`。执行器用三秒闹钟终止死锁，正常退出码为零。

## 子进程启动与线程快照

游戏进程派生的执行助手不能复用父进程的文件描述符对象、锁或日志回调。执行前的
close、dup、fcntl 和错误管道写入使用系统原语，保留真实返回值与 errno；路径重定向
仍由现有 chdir/execve 路径完成，不改命令、账号或游戏返回结果。

启动快照优先保留 Unity 和主线程，再去重并限量记录辅助线程。读取自身线程的
等待状态时须绕开容器给访客提供的 proc 文件视图，否则任务 comm 被归一化后无法
找到 UnityMain。原始读取只允许当前进程的任务和经 PPid 核对的直属子进程，输出
固定角色、状态、等待函数及系统调用编号；不输出命令、参数、环境或任意线程名称。
权限拒绝仍显示 unavailable。执行前的描述符准备与 exec 阶段分别记录，不再把
“未到 exec”解释为“没有子进程”。这些边界检查不代替受影响设备的游戏启动验收。

部分 Bionic 构建会在 execvp/execvpe 内联公开 execve 包装器，直接调用隐藏的
系统调用入口。仅接管公开符号会漏掉 PATH 搜索、脚本启动的容器路径及环境传递，
也会让阶段日志误停在此前的 fcntl。现在只在当前 libc 的可读执行段中核对完整
ARM64 execve 短函数，唯一匹配后复用同一执行路径；未知指令不猜测，不修改
系统的 PATH 搜索、脚本回退或真实错误返回。新旧公开入口重合时只安装一次。

共享阶段记录中的 PID 也可作为子进程候选；每次仍重新验证 PPid，再读取有界
等待状态。任务 children 文件不可读、候选已退出或 PID 已复用时明确保留失败状态。
`native-exec-routing-tests.cpp` 使用完整发行库检查三个执行入口的路径、PATH、
拒绝访问和文件缺失结果；其通过不能单独证明特定设备的黑屏已恢复。

## 固定槽退出记录与模块映射

原生退出记录采用 96 个 384 字节槽，文件可能包含空洞。导出时读取整个文件（上限
64 KiB），仅保留固定格式的数值记录；不能用普通日志的尾部截取，否则会丢失较早的
事件类别。终止事件每类保留前八条，故障 PC 与返回地址各保留最近八条。故障入口
记录也可能来自运行时正常处理的信号，不能单凭一条 fault 记录判定进程崩溃。

库映射按允许的模块分别限量，合并地址与文件偏移连续的执行段，避免 libc 或 hook
拆分出的页面占满全局名额。启动前 30 秒每五秒检查一次，之后恢复每分钟检查；只在
内容变化时写入。仅记录库名、地址范围与文件偏移，不导出完整路径、游戏文本或账号。
缺少故障地址对应模块或退出堆栈时，应保留原因未明，不能根据系统版本推断根因。

## Android 10/11 startup SIGSEGV comparison

The following cases are still open. The two reports have a common sequence worth comparing, not a proven common fault or a reason to change sandbox behavior.

| Report | Actual archived build / Android | Repeatable native finding | Immediately preceding evidence |
| --- | --- | --- | --- |
| [#125](https://github.com/gravere/BYBUS/issues/125#issuecomment-7546028711) | 1.1.20 b295, game b506, Android 10 | All three fresh crashes and three older retained traces resolve PC to `libc.so+0x6acf0`, 3.8–4.3 seconds after native trace initialization. | In all three fresh traces, the same thread records `uid_lookup outcome=absent role=launcher branch=default`, then the `getPackageUid` result is absent 1 ms before the fault. Earlier traces confirm the timing but do not identify the target role. |
| [#127](https://github.com/gravere/BYBUS/issues/127) | Attachment is 1.1.19 **b294** despite the issue description saying 1.1.20; game b506, Android 11 | Six retained traces resolve PC to `libc.so+0x86340`, 2.2–2.8 seconds after native trace initialization. One captured return address maps to `libunity.so+0x8e9d88`; the others are not mapped by the snapshots. | An absent `getPackageUid` result on the same thread is 0–1 ms before each recorded fault; this b294 build does not capture the target role. The container-service `DeadObjectException` documented in the latest trace is 81 ms after the main-process fault. |

The offsets are file-relative within the captured module mappings and are not matched symbols across vendors or platform builds. The signal record's `target=1` is the signal code, not the fault address. This comparison does not establish which instruction/caller created the invalid value, whether the launcher lookup causes the native failure, or whether #127 queries the same target. The newer #125 traces do not implicate microG as the lookup target. Android's package manager treats a negative Binder UID as not found on [Android 10](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-10.0.0_r47/core/java/android/app/ApplicationPackageManager.java) and [Android 11](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-11.0.0_r48/core/java/android/app/ApplicationPackageManager.java); do not return a fabricated UID or expose an isolated package as a workaround.

Next discriminators are a new #127 capture using b295 or later to compare the fixed lookup category, same-device comparison with the unmodified game at the same version if available, and a bounded native backtrace with build IDs from an authorized reproduction on the corresponding firmware. Retain only module names and offsets, fixed package roles, the signal class, and the outcome; do not include package inventories, account information, or raw process memory. No startup, package isolation, or signal handling behavior is changed by this comparison.

### Android storage-path candidate

The ARM64 split for game b506 matches both diagnostic packages' reported split size and game signing certificate SHA-256. Against that split's stock Unity ELF (build ID `fc237cb45d9dae85`), the captured #127 return address follows a `strlen` call fed by JNI's UTF-8 conversion of `java.io.File.getPath()`. The native callers of this helper first obtain Android's files and external-files directories. The traces do not show the fault address or which `File`/JNI operation supplied the unreadable input. All twelve Android 10/11 return-address records have the same 4 KiB page offset; the #125 logs still do not map the caller to a module. No new uploads were found on either report during this follow-up.

In [Android 10 StorageManager](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-10.0.0_r47/core/java/android/os/storage/StorageManager.java) and [Android 11 StorageManager](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-11.0.0_r48/core/java/android/os/storage/StorageManager.java), the external-directory path obtains storage volumes using a UID lookup for the current operation package. A missing UID returns an empty list before reaching the storage service, and [ContextImpl](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-11.0.0_r48/core/java/android/app/ContextImpl.java) can then return no external files directory. Since both diagnostic bundles see valid mapped directories, this suggests a route problem rather than proof of damaged or unwritable files. The existing negative launcher UID diagnostic now adds a bounded fixed category to distinguish the framework volume caller from unclassified origins; it retains neither identities nor stack frames. It never changes UID lookup behavior.

A derived game context can keep the existing isolated file route when its display package label differs from the owner confirmed by application metadata. Explicit foreign package requests never select this route, and explicit game requests require matching returned metadata. This closes a compatibility gap in normal framework context factories; neither reporter has yet validated it, and the archives do not identify which raw context, if any, escaped the wrapper at the recorded crash.

### Matched b296 reporter follow-up

[Android 10 Y52s](https://github.com/gravere/BYBUS/issues/125#issuecomment-7557477098) and [Android 11 Mi 10 Pro](https://github.com/gravere/BYBUS/issues/127#issuecomment-7560531220) both identify b296 and game b506 inside their archives. Three Android 10 starts and two Android 11 starts record the framework volume UID lookup failure on the faulting thread 1–3 ms before SIGSEGV. A capture from each device across the available builds resolves to the same return site in stock Unity. The new Mi 10 Pro captures lack the mapping for their return addresses. None supplies the exact fault argument or the full native stack. This defeats the hypothesis that b296's derived-context correction covered all affected paths; it does not establish that the negative UID result caused the fault.

On AOSP Android 10 and 11, `ContextImpl` rebuilds external-directory candidates through `Environment` on every plural directory API call. The guest wrapper implements those APIs separately using its own app-scoped directory mapping. To distinguish these paths, the existing bounded missing-UID observation now records only a fixed storage-path category. An ordered framework storage → app-directory builder → exact matching ContextImpl call gets a files/cache/OBB/media label. An observed Environment builder without a ContextImpl frame is a separate category only for an uncropped trace; it does not prove why that API was called. Other cases stay unknown. No UID, access control, package visibility, context, or directory return value changes. This is a diagnostic change, not a crash fix.

Acceptance for a future fix: compare repeated cold launches to the lobby on both affected Android builds, with a same-version unmodified game as control where available. Confirm the prior upgrade route keeps existing resources usable and does not prompt for a full download. A working newer device only checks for regressions and cannot close the original reports.

### Framework operation identity during storage queries

The b299 Android 10 follow-up identifies the direct `Environment.getExternalStorageState()` route. This static framework route does not pass through the guest Context wrapper. On Android 8–12, `StorageManager.getVolumeList` resolves the current operation package before making its storage-service call; filtering that framework query can therefore prevent the existing volume proxy from being reached.

For the Limbus guest only, the package manager proxy now forwards this exact framework-owned host-package query to Android, with the original arguments and real user. The result is Android's actual UID or failure. Ordinary guest package queries, foreign users, storage permissions and newer platform routes remain unchanged. A bounded diagnostic records only whether this framework lookup resolved. Regression tests cover the platform range, caller, package role, user and stack constraints. This corrects the missing framework route; it does not yet prove that the reported Android 10/11 native crashes have stopped on those devices.

### Verification of the installed application and the startup path

A matching base path alone cannot establish that an existing registration is current. The host compares both package owners, the manifest version, the base path and the complete list of split paths (in any order) before reusing an installation. A mismatch goes through the existing import transaction and is checked again before committing it. This does not change package visibility, certificates or the result of any game checks.

On mixed-ABI devices, the native libraries loaded in the ARM64 container must be compatible with the engine, including libraries of bundled multi-ABI services. The launcher validates the installed files against the ARM64 entries in the signed component and uses its existing transactional library repair if needed. A correct ABI does not establish that a translated environment is supported by the game.

For API 26–32 an already resolved operation package and UID pass directly to the storage service without another virtual package lookup. The bounded `volume_query` result distinguishes an available volume from an empty or invalid result. A missing internal files directory may reuse the existing game mapping. No official app data is copied or deleted.

A game Activity callback is a handoff. The launcher also checks the current launch receipt, live session and Android exit evidence. It treats a confirmed early exit with no resumable game as a failed launch. A missing callback, a translation error or an exit from an earlier process cannot establish that the game was terminated. Signal 9 alone does not identify the sender. Native signal samples can include handled faults and should not be read as Android exit reasons.

Verify with repeated cold launches to a translated lobby on the affected system, including an upgrade with existing local files. A reference StorageManager test, an ELF check or a passing build covers only its own path.
