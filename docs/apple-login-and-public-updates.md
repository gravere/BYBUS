# Apple 登录与公共更新查询

## 登录边界

Apple 登录由游戏现有 Firebase OAuth 发起，BYBUS 不注册替代 OAuth 客户端、不接收密码、不更改游戏客户端标识或证书。容器只桥接已核实的官方浏览器授权流程与回调。回调必须绑定本次游戏会话，限定 scheme、host、路径和 Firebase 所需字段；不复制任意 Bundle、Binder、组件或浏览器 flags。Firebase 继续验证事件、加密结果与账号状态。日志不输出授权 URL、结果、令牌或用户信息。

游戏构建 494 的 `GenericIdpActivity` 先解析无 data 的 ACTION_VIEW，再启动官方 handler；返回读取 `link/eventId/encryptionEnabled/firebaseError` extras。`apn` 同时参与生成浏览器回跳目标，不能换成 BYBUS 包名。专用、非导出的 WebView 授权窗口保留原 URL，截获发往原版包的回跳，仅在已绑定事件且顶层为原 Firebase handler 时传递上述有界字段。没有 JavaScript bridge、任意外部跳转或网页证书豁免。真实 Apple 账号授权需要另行验收。

## 等待授权地址

点 Apple 后，游戏先向 Firebase 请求授权地址。SDK 的等待页出现后，BYBUS 会在约 150 毫秒后显示进度。若等待页始终没有打开，启动提示会单独说明。此时还没进入 Apple 网页，切换浏览器无法补上游戏尚未返回的地址。

前台等待约 4 秒后会显示连接提示。系统提示 Wi-Fi 需要认证时，先完成网络认证。若网络已经可用但仍收不到地址，可以继续等待，或点「取消并返回游戏」，换个网络再从原入口发起。网络提示只读取系统连接状态，不收集账号资料。网页组件没有及时挂载时，只对当前窗口做有限重查。

等待页累计可见且持有焦点 75 秒后，按取消流程返回。短暂离开窗口不会使超时检查失效。取消时从一个无数据的私有窗口回到原 Firebase Activity，由 SDK 处理退出。已结束会话的迟到请求不能顶替当前窗口。授权网页一旦打开，等待地址的倒计时就停止。

竖屏内嵌启动后，登录页可能短暂让游戏恢复到前台。BYBUS 会等玩家真正回到同一个游戏窗口并取得焦点，才重新检查渲染画面。手动选全屏或关闭游戏会撤销这次恢复。

b509 的授权 Activity 使用 singleTask。部分系统在窗口结束时未通知容器清理记录，导致下一次登录或绑定仍发给已销毁的窗口。BYBUS 在当前 Apple 授权页最终销毁时，按该页的窗口令牌清理任务记录。旋转重建、普通暂停与其他登录方式不触发清理。验证时应在同一游戏进程内从账号设置打开授权页、取消、再次打开并确认页面可见。诊断仅记录清理是否命中。

## WebView 检查与重试

授权窗口在 API 26 及以上读取 Android 实际选择的 WebView provider，并在构造后重新读取；不按系统版本猜内核，也不设置未经复现的最低版本。旧系统或查询不到 provider 时仍正常尝试构造。构造或配置失败时才显示系统网页组件设置入口，返回后重新查询，但不会重放旧 URL；用户须回游戏发起新尝试。

诊断区分组件选择／初始化、渲染进程退出、页面开始、可见提交和加载完成。仅记录固定阶段、数值与所选网页组件的系统包信息，不采集页面内容或认证数据。可见提交仍不证明 JavaScript 就绪、登录成功或帐号已绑定。SSL 默认拒绝规则和原 Firebase 验证不变。

## 公共查询

匿名 GitHub REST 配额按公网出口 IP 共享。仅在每台设备上降频不能解决用户数量增长和共用代理造成的耗尽。

- 应用版本与 APK 地址从正式发行的公开更新清单取得，下载使用固定版本的网页资产地址，保留文件长度、SHA-256、包名、版本和签名验证，不再依赖 releases/latest 或 assets REST。
- 零协正式版本由仓库工作流集中获取并验证，只发布版本、发布时间、确切资源名/URL/摘要至 `updates` 分支。客户端读取静态 JSON，不携带 GitHub 凭据。
- 首页与启动使用同一份缓存和串行查询。短期重复请求合并，缓存跨进程重启保留；错误不清除可用译包。ETag 条件请求减少传输，但不把匿名 304 当作免配额。
- 静态源与旧 API 的限流状态分离，旧版本的等待截止时间不能阻断新地址。遵守新地址自己的 Retry-After，失败使用有界退避。
- 工作流失败保留最后成功的元数据；超过新鲜度窗口不得显示已是最新。首次联网失败仍明确提示，不能用未知包或失效数据冒充最新版本。

工作流每小时的 7/27/47 分钟触发，发布时间以 GitHub Actions 实际调度为准；调度可能延迟。静态信息最多接受 6 小时内的同步时间。客户端短时间重复检查使用 30 秒 HTTP 缓存，零协主页与启动复用 5 分钟的验证结果，过期后再查询。普通失败最少等待 1 分钟并逐步退避；明确限流遵守服务端更晚的截止时间。应用升级移除旧 REST 等待键和零协旧 `.retry` 文件，只清理接口状态，不清理译包、游戏数据或有效快照。ParaTranz 和用户自定义下载链接独立处理各自的网络状态。

登录返回、异常回调、重复查询、缓存重启、静态数据失效和更新完整性分别验证。模拟验证与真实 Apple 账号登录明确区分。

## Activity 回调与恢复顺序

Google 账号选择器和登录网页会分别创建自己的窗口。BYBUS 在账号页出现时暂停游戏画面采集和操作，回到游戏再接续。Google 网页组件延迟出现或切回前台后被替换时，只校正阻止网络加载或仅使用缓存的设置，既不读取页面内容，也不重新提交授权表单。账号选择器返回、Google 授权结束和游戏进入大厅是三个不同的阶段。

Google 身份页与授权页使用同一条有结果的宿主桥接链。保留原 PendingIntent
的不可变属性，结果目的地由容器服务保存，不依赖给不可变请求追加 extras。
身份页解析或启动失败时结束桥接并返回取消，不能另起一个无法回传结果的页面。
身份页创建、恢复、结束和桥接回传写入有上限的独立阶段记录；只记录固定组件别名、
时间、进程和真实结果码，不保存账号、凭据、Intent 内容或认证网址。
这条记录不依赖厂商是否开放或加密 logcat。

Firebase Auth 23.2.0 的 `GenericIdpActivity.onNewIntent` 只保存 Intent，实际的结果解密、事件校验和本地广播发生在 `onResume`。Android 12 起，`ActivityThread.handleNewIntent` 接收 `ActivityClientRecord`，旧的 `(IBinder, List)` 镜像不再适用；直接调用该方法还会漏掉标准的 pause/newIntent/resume 顺序。

容器在 Android 9+ 通过系统 `ClientTransactionHandler.executeTransaction` 执行 `NewIntentItem`，由原生命周期执行器恢复页面；按实际方法签名支持 Android 15 的 token-on-item 和 Android 16 的构造器入口。旧系统保留原完整 `performNewIntents` 调用。任务先排入结果再移到前台，避免先恢复旧 Intent 导致 SDK 取消授权。找不到目标或平台接口时显式记录失败，不能静默当成送达，不修改 Firebase 会话或凭据。

回归必须覆盖目标已恢复、目标处于后台、返回后 SDK 风格的 onResume 消费，以及失效 token；仅验证 Intent 内容不足以证明路由正确。

诊断 #69 同时记录到容器服务死亡后，应用信息、运行进程及账号枚举仍命中失效 Binder。上述只读查询遇到 `DeadObjectException` 时清除客户端引用并重新获取一次，第二次失败仍抛出真实错误；不重放登录、购买、安装或其他写操作，不把空结果伪装成查询成功。进程初始化与授权返回增加不含 Intent、URL 或账号的有限阶段记录，避免系统清空 logcat 后只剩笼统的启动 -1。

手动刷新须贯穿界面、仓库和公共缓存：跳过成功缓存及本地网络错误退避，仍遵守当前地址明确返回的限流截止时间。自动检查继续合并与退避，不能用上次失败冒充一次新的联网检查。汉化资源的手动更新也走同样入口。

Apple 授权窗口独立允许登录所需 Cookie；仅跟踪允许的顶层导航，不读取 Cookie 或网页内容。回跳判定以已观察到的官方 handler 请求为准，不只依赖 WebView 尚未更新的 getUrl；结果仍须绑定原事件并交还原 Firebase SDK 验证。取消、网页故障和无效结果必须有可返回的状态，不能静默吞掉回跳。

旧网页组件的脚本兼容错误可能不会触发主文档加载失败。授权页对 SyntaxError 和 ReferenceError 仅记录固定分类，最多各一次，不输出控制台内容、来源地址或调用栈；同时显示实际组件版本和系统设置入口。该提示不取消正常导航，也不代表账号校验失败。组件异常、网页失败、渲染退出和长时间加载均可进入组件设置；更新后由用户返回游戏重新发起原登录或绑定操作，不重放过期授权。

外部浏览器备用仍有未解决的回调限制，当前不作为可用登录方式。游戏 Firebase Android handler 依据原 `apn` 生成指定原版游戏包的返回 Intent；直接交给系统浏览器会离开容器。Chrome Auth Tab 将自定义 scheme 回传为 URI，不保留这条返回所需的 event/link extras。增加 `redirectUrl` 也不会覆盖 Android 原生分支，且自定义域须由原 Firebase 项目授权。不能为实现跳转而替换原包、证书、会话或加密字段；必须先验证完整的同会话返回及 SDK 消费结果，再开放备用入口。

授权入口诊断使用固定阶段：`APPLE_SDK_REQUESTED`、`APPLE_SDK_CREATED`、`APPLE_BROWSER_PROBE`、`APPLE_BROWSER_REQUEST`、`APPLE_WINDOW_DISPATCHED`、`APPLE_PAGE_STARTED/FINISHED/FAILED`。SDK 创建值的位 0/1 分别表示游戏包与 Apple provider 匹配；浏览器请求值的位 0/1/2 分别表示原授权页存活、无 selector、现有认证策略匹配。页面失败只记录 WebView 错误码或 HTTP 状态码，不记录 URL、查询参数、账号或令牌。不出现阶段记录只说明没有捕获到该阶段，不能据此认定用户未点击，更不能把窗口打开视为绑定成功。

microG 添加账号可能调用 finishAndRemoveTask。若 LoginActivity 是当前游戏/登录任务中的子页面，只结束该登录页并保留真实账号回调及父页面；独立任务的退出行为不变。Android 12+ 的 ActivityClient 和旧 ActivityManager 路径须共用同一判断，不修改账号结果或自动创建账号。

参考：[Firebase Android Apple 登录流程](https://firebase.google.com/docs/auth/android/apple)、
[WebViewClient 回调边界](https://developer.android.com/reference/android/webkit/WebViewClient)、
[每个 WebView 的第三方 Cookie 设置](https://developer.android.com/reference/android/webkit/CookieManager#setAcceptThirdPartyCookies(android.webkit.WebView,%20boolean))，
以及固定版本 microG 的 [LoginActivity](https://github.com/microg/GmsCore/blob/v0.3.17.252432/play-services-core/src/main/java/org/microg/gms/auth/login/LoginActivity.java)
和 [AuthSignInActivity](https://github.com/microg/GmsCore/blob/v0.3.17.252432/play-services-core/src/main/kotlin/org/microg/gms/auth/signin/AuthSignInActivity.kt)。
