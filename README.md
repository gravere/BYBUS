<p align="center">
  <a href="docs/assets/bybus-icon.png"><img src="docs/assets/bybus-icon.png" width="88" height="88" alt="BYBUS 应用图标"></a>
</p>

<h1 align="center">BYBUS</h1>

<p align="center">
  在 Android 上用中文玩《边狱巴士》，免 Root<br>
  在官网查资料、找队伍，回到手机一键导入
</p>

<p align="center">
  <strong><a href="https://bybus.org/">BYBUS 官网</a></strong>　·　
  <strong><a href="https://github.com/gravere/BYBUS/releases/latest/download/BYBUS-Android.apk">下载最新版 BYBUS</a></strong>　·　
  <a href="https://pan.quark.cn/s/f977810e52ce">夸克备用下载</a>　·　
  <a href="https://github.com/gravere/BYBUS/releases/latest">更新内容</a>　·　
  <a href="#问题反馈">问题反馈</a>
</p>

<p align="center">
  如果 BYBUS 帮到你了，手头宽裕的话也可以去 <a href="https://ifdian.net/a/bybus">爱发电</a> 支持一下，纯粹自愿，不发电也完全一样用
</p>
<p align="center">
  <a href="https://www.bilibili.com/video/BV1TXUsz9EFt/"><img src="docs/assets/bybus-1.4-cover.png" width="620" alt="BYBUS 1.4 官网上线，演示找队伍、查百科和导入配置"></a><br>
  <a href="https://www.bilibili.com/video/BV1TXUsz9EFt/">看 1.4 演示 · 1 分 21 秒</a>　·　
  <a href="#开始使用">首次安装</a>　·　
  <a href="#夸克里的文件怎么选">网盘文件怎么选</a>
</p>

## 官网能做什么

- **第一次用**，在 [首页模拟器](https://bybus.org/) 点「新手教程」，切到手机或平板预览，跟着走一遍。也可以直接看[图文指南](https://bybus.org/guide)。
- **想找一套能用的队伍**，先看[巡航配置](https://bybus.org/configs)里的阵容和打法。比如搜「兔子洞」或「破裂快感」，再在手机的「发现队伍」搜同名方案，点「一键导入」。导入后可先改队伍，载入任务和启动巡航由你决定。
- **想查技能**，打开[边狱百科](https://bybus.org/wiki/egos)，对照觉醒、侵蚀、被动和消耗，也能查人格、饰品和主题卡包。注册后可以发布或收藏配置、私信作者，在个人主页查看收藏和等级。

[查看 1.4 完整更新](docs/release-1.4.md)　·　[如何分享队伍、任务和规则](docs/configuration-share-code.md)

## 开始使用

**已经在用 BYBUS？** 直接覆盖安装最新版 APK，保留原来的账号、资源和设置。继续用「跟随系统」就能照常玩，不用重新导入游戏。

首次使用需要 [Android 8.0 及以上的 64 位 ARM 手机或平板](docs/android-runtime-portability.md)。装好 [BYBUS](https://github.com/gravere/BYBUS/releases/latest/download/BYBUS-Android.apk) 后，按自己的情况选一种方式。

| 你的情况 | 怎么开始 | 以后在哪更新游戏 |
| --- | --- | --- |
| 手机上有原版，想继续用应用商店更新 | 保持 **跟随系统**，从 BYBUS 启动游戏 | 在商店更新桌面原版，下次启动时自动同步 |
| 手机上有原版，想让两个版本分开更新 | 打开「设置与工具 → 游戏更新」，点 **从桌面创建副本** | 在 BYBUS 点「检查本体更新」，只更新独立副本 |
| 手机上没有原版 | 在「数据迁移」导入 **完整游戏**，或在「游戏更新」导入独立安装包 | 同样在 BYBUS 里更新，无需另装桌面原版 |

按首页提示准备[都市零协会](https://github.com/LocalizeLimbusCompany/LocalizeLimbusCompany)中文包，点「启动游戏」，登录后补齐缺少的资源。**只想用中文玩，到这里就可以了。** Mod、AI 翻译和巡航均可按需开启。需要网络加速时，请在加速器里选择 **BYBUS**。

[看 1.3 演示 · 独立更新和整包迁移](https://www.bilibili.com/video/BV1yDmZzgEWS/)

<details>
<summary>切换会丢数据吗？用了独立副本，还能切回去吗？</summary>

两种方式共用 **BYBUS 内** 的登录状态和已下载资源。退出游戏后，在「设置与工具 → 游戏更新 → 运行方式」切换。

- **切到独立副本后**，BYBUS 可以单独启动和更新游戏。建议先确认能正常进游戏。如果准备卸载桌面原版，请先绑定其中的游客账号，卸载会清除原版自身的本地数据。
- **切回跟随系统时**，装回同签名的官方游戏，把桌面原版更新到和副本相同或更高的版本，再切换即可。
- **有增量更新时**，下载按钮会显示预计流量。旧文件不匹配或来源只提供完整包时，需要下载整包。[查看更新原理与适用条件](docs/multichannel-game-updates.md)

</details>

<details>
<summary>登录 Google 或 Apple、返回启动器设置</summary>

- **Google**　在游戏登录页添加或选择账号。BYBUS 与手机系统分别保存登录状态，同一账号需要在 BYBUS 中再添加一次。改过密码时，到「设置与工具 → Google 账号与付款 → 已保存的账号」移除旧登录，再重新添加。手机系统里的账号不受影响。
- **Apple**　在游戏登录页选择 Apple，按授权窗口提示完成登录后返回游戏。
- **游戏已经打开**　点桌面图标会返回游戏。长按图标选择「管理 BYBUS」可打开启动器首页。

</details>

### 夸克里的文件怎么选

**只更新 BYBUS**，可以从 GitHub 下载，也可以在[夸克分享目录](https://pan.quark.cn/s/f977810e52ce)打开「BYBUS 启动器（稳定版）」，选择最新的 APK。

**需要游戏文件**，从下面三份中选一份，直接导入 BYBUS，**不用解压**。表中大小对应《边狱巴士》1.121.1。

| 文件 | 适合谁 | 在 BYBUS「设置与工具」里的入口 |
| --- | --- | --- |
| **完整游戏** ZIP，约 21.56 GB | 本体和资源都没有，想一次导入 | 数据迁移 → 迁入 → 导入完整游戏 |
| **仅本体** APKS，约 1.55 GB | 已有资源，或想进游戏再下载资源 | 游戏更新 → 导入独立安装包 |
| **仅资源** ZIP，约 20.01 GB | 已有桌面原版或独立副本，只缺数据 | 数据迁移 → 迁入 → 仅资源 → 选择资源包 |

导入大文件前请给解包和安装留出空间。游戏包不含账号，中文包在 BYBUS 里单独准备。

## Mod 与背景音乐

打开「设置与工具 → Mod 与背景音乐」。导入后可以先看立绘、预览战斗动作或试听语音，再决定启用哪些包。

[看 Mod 与音乐演示 · 1 分 15 秒](https://www.bilibili.com/video/BV14oCDzEEGP/)　·　[支持的格式和兼容范围](docs/mod-package-format.md)

| 想换什么 | 怎么设置 |
| --- | --- |
| 立绘、动作、语音或文本 | 点「导入 Mod」，可批量选择 ZIP、7z、[RAR5](docs/rar5-mod-import.md)、carra、carra2。查看匹配结果，打开对应开关，下次启动游戏生效。 |
| 登录页和大厅音乐 | 把音频加入音乐库，分别给两个场景选歌。只设一个场景，另一个保留原声。 |
| 中文字体 | 标题和正文可以用不同字体。导入 TTF、OTF 或 TTC 后先预览，缺字由内置字体补齐。 |

**更新后仍缺动作或串角色？** 请用原作者的压缩包重新导入一次，启用新导入的版本，停用旧版。旧版转换时漏掉的动作需要从原包重新读取。

两个包改了同一资源时，**列表靠后的包优先**。同一人格使用完整战斗外观时，单独的动作帧不会叠加。在「查看与管理」里调整顺序或停用，再启动游戏即可。BYBUS 只加载能识别的资源，不运行包内的 DLL、脚本或安装器。

## 巡航

**星光替补怎么轮换？** 在「编辑队伍」里先选出战罪人，再点「星光替补轮换 → 选择替补人格」。未出战的罪人可以各选多个已拥有人格。每次新开镜牢时按游戏里显示的星光加成选人，同分优先选休息加成高的，仍相同就轮换。继续原探索和日常采光不会触发轮换。

导入带替补的队伍时，可以改选自己拥有的人格，或取消替补再导入。要分享替补，请使用 BYBUS 配置，AALC 格式不带替补名单。

**发给朋友**时可用在线短码，队伍和所选任务内容没变时会复用原码。持码人能读取你分享的内容。想在本地备份就用离线码，旧版分享码仍可导入。

**巡航负责跑任务，战斗领航负责回合选招。** 可以让巡航按计划刷采光，也可以在自己操作的战斗里单独打开领航。

在「设置与工具 → 巡航」开启后，按 **队伍 → 任务 → 开始** 操作。巡航默认关闭，使用自动操作前请了解游戏规则和账号风险。

1. **选队伍。** 从「发现队伍」导入官网方案，从游戏同步，或导入游戏编队码、AALC 配置、BYBUS 分享码。BYBUS 分享码还可以带上任务、逐层卡包、饰品和商店策略。切队会切换战斗策略，点「载入任务」并确认才会替换当前任务。
   分享时可选[离线码或在线短码](docs/configuration-share-code.md)。带任务分享会一并保存这支队伍实际使用的领航规则。对方载入后可以单独调整，不会改动自己的全局领航。在线短码以 `BB-` 开头，选中的内容会保存在 bybus.org，持码人可读取。
2. **排任务。** 经验、纺锤采光可分开设战斗和跳过次数。镜像迷宫可逐层选卡包、刷新次数和商店策略，设置开局饰品、观测预算、每周加成与领奖方式。用「保存到队伍」关联常用任务，或在「我的任务配置」里保留多套方案。
3. **核对消耗再开始。** 在游戏悬浮窗点「开始巡航」，核对队伍和消耗后点「确认开始」。领奖扣星芒上限只对本次启动有效。状态页可看任务用时、失败原因和实际读到的结算奖励。

**想手动接管时，先点「暂停」。** 巡航中临时点击或长按游戏画面，松手后会重新识别当前页面并继续。主动暂停后，点「继续」才会恢复。

> [!IMPORTANT]
> 镜像迷宫轮数设为 **0** 会连续运行，直到无法领奖、达到限制或需要处理异常。狂气和脑啡肽盒子须单独开启补给，**开启后上限填 0 表示不限次数**。首次使用建议先跑一轮。

<details>
<summary>中途转困难、领航规则和 E.G.O 怎么设？</summary>

- **选层。** 普通目标为 1–5 层，困难为 1–15 层，受游戏解锁进度限制。普通开局可选第 2–5 层转困难，最晚到本轮目标层，转后最多打到第 5 层，最多用一次每周加成。想打更高层或一次用多次加成，请从第一层选困难。
- **战斗领航。** 从悬浮窗单独开启时使用全局规则，战后自动待命。巡航使用编队码自带的领航规则时，想换成自己的打法，可在「队伍配置 → 战斗策略」选择「跟随全局」。打开「常用打法」可以套用首回合缺三技能就守备，点规则可更换人格、回合和动作。「高级编辑」保留阵容、指定招式、理智、状态和目标等条件。领航规则和卡包事件选项都能单独分享。
- **仅迷宫首战守备。** 在「守备计划」选好对象、回合及「仅迷宫首战」，后续战斗照常选招。也可按楼层和持有饰品切换策略。
- **关底饰品。** 在「饰品与关底苦难」开启「关底优先高阶饰品」，同阶时仍按原规则选。默认关闭。
- **管理商店。** 想留材料就选「保守合成 · 只用三件」。允许用星芒提高概率时可设每局上限。出售闲置饰品时可以限定只卖所选体系以外的饰品。
- **息屏挂机。** 运行中从悬浮窗打开黑色遮罩，双击返回。它不会锁定手机。实际锁屏后能否持续运行，取决于设备的后台管理。
- **指定 E.G.O。** 为已装备的 E.G.O 设置卡包、回合、理智和次数条件，可选演出加速。单人不稳定超频需单独开启，游戏允许时才会使用。多人友伤另行授权。

[巡航设置与限制](docs/game-automation.md)　·　[战斗领航演示](https://www.bilibili.com/video/BV1TfyPzsE61/)

</details>

## 选择汉化与 AI 翻译

点首页的汉化栏，或进入「设置与工具 → 汉化 → 汉化源与更新」。

- **用零协汉化**　默认在启动前检查更新，也可手动刷新。
- **用自己的译文**　导入 ZIP 或 7z 汉化包，可保留原样，也可让零协只补空缺。在「导入包设置」里添加下载链接，后续就能检查更新。
- **用 AI 补译**　接入自己的 API，按剧情、战斗等类别筛选未覆盖条目，或从原文新建译本。确认范围后，所选文本会发给配置的服务商，可能产生费用。请勿将 API 密钥写进反馈。

[汉化来源与数据说明](docs/translation-sources.md)　·　[AI 翻译与校对](docs/ai-translation-quality.md)

## 更新与维护

**更新 BYBUS 请直接覆盖安装，先别卸载。** 卸载或清除数据会移除 BYBUS 内的本地资源和设置。游戏、启动器和中文包分别更新。

| 需要更新的内容 | 在「设置与工具」中打开 |
| --- | --- |
| BYBUS | 「应用更新」，也可以下载[完整 APK](https://github.com/gravere/BYBUS/releases/latest/download/BYBUS-Android.apk)覆盖安装 |
| 官方游戏 | 跟随系统时更新桌面原版，独立副本在「游戏更新」里检查本体更新 |
| 汉化包 | 「汉化 → 汉化源与更新」 |

<details>
<summary>换机、修复、游戏方向和桌面图标</summary>

### 资源备份与迁移

打开「数据迁移 → 迁出」，在「完整游戏」下点「整体导出」，把原版安装包和已下载的资源一起保存为 ZIP。新设备已有游戏本体时，选「仅资源」即可。两种 ZIP 都可在新设备的 BYBUS 中直接导入，无需解压。

**迁移包不含账号、汉化、Mod 或任务配置。** 换机前请确认账号已绑定。汉化包可从「管理当前汉化源」单独导出。已 Root 的设备还可从本机原版导入资源。

- 如果首页出现「启动中断」，点开可检查游戏本体更新。已安装桌面原版的用户也可以单独打开它，原版使用自己的账号和数据，本次不会加载汉化、Mod 或巡航。信号 9 只表示进程被结束，不能据此判断是内存不足。
- 游戏启动或汉化异常时先导出诊断，再尝试「修复」。修复会关闭游戏，保留账号和已下载的游戏资源。
- 在「游戏与账号 → 游戏方向」选择跟随游戏、自动横屏、横屏或反向横屏，重启游戏后生效。

### 桌面图标

「桌面图标」可换内置样式，也可选图片、自定名称后点「应用到桌面」。自选图片创建桌面快捷方式，原应用图标仍会保留。请勿为移除原图标而卸载应用。

</details>

## 问题反馈

**[提交 Bug 或功能建议](https://github.com/gravere/BYBUS/issues/new/choose)**

遇到故障，请在问题出现后尽快打开「设置与工具 → 导出诊断」，**先保存诊断 ZIP，再重启或修复**。选对应分类，写清上一步操作、预期和实际结果，上传导出的 ZIP。截图和录屏可以补充说明。

- 标记为 `bug` 的报告必须附 BYBUS 诊断包。表单只接受 ZIP，提交后还会检查包内结构。缺包或文件不符时，系统会标记「缺少诊断包」并关闭报告。编辑原帖正文补传有效诊断包即可自动重开。
- **附件公开可见。** 上传前请检查并遮盖个人信息，勿附账号密码、验证码、支付信息、完整游戏资源或存档。功能建议无需诊断包。

## 文档与贡献

[构建指南](docs/building.md)　·　[项目架构](docs/project-architecture.md)　·　[Android 适配](docs/android-runtime-portability.md)　·　[第三方声明](THIRD_PARTY_NOTICES.md)

<details>
<summary>早期版本演示、界面预览和 1.0 保留版</summary>

### 宣传视频

[1.1 巡航介绍](https://www.bilibili.com/video/BV12pkxzrEp7/)　·　[下载 1.1 原片](docs/assets/BYBUS-1.1-promo-1080p60.mp4?raw=1)　·　[1.0 汉化介绍](docs/assets/BYBUS-promo-1080p.mp4?raw=1)　·　[保留版 1.0.151](https://github.com/gravere/BYBUS/releases/tag/v1.0.151-build.207)

### 界面预览

<p>
  <img src="docs/assets/screenshots/home.png" width="30%" alt="首页">
  <img src="docs/assets/screenshots/sources.png" width="30%" alt="汉化源与更新">
  <img src="docs/assets/screenshots/settings.png" width="30%" alt="设置与工具">
</p>

</details>

## 许可证

BYBUS 是非官方社区项目，与 Project Moon 无隶属关系。原创代码采用 [GPL v3](LICENSE)，第三方组件和翻译保留各自的版权与许可。

## 致谢

感谢以下项目提供的汉化资源与基础组件。

| 项目 | 在 BYBUS 中的用途 |
| --- | --- |
| [都市零协会 / LocalizeLimbusCompany](https://github.com/LocalizeLimbusCompany/LocalizeLimbusCompany) | 默认简体中文汉化资源、译文校对与持续更新，以及来源图标 |
| [VirtualApp](https://github.com/ServenScorpion/VirtualApp) | 运行游戏的 Android 应用容器 |
| [microG / GmsCore](https://github.com/microg/GmsCore) | 容器内的 Google 服务与商店兼容组件 |
| [更纱黑体 / Sarasa Gothic](https://github.com/be5invis/Sarasa-Gothic) | 游戏中的中文字体 |
| [Android Open Source Project](https://source.android.com/) 与 [AndroidX](https://developer.android.com/jetpack/androidx) | Android 基础组件、APK 签名验证与界面框架 |
| [Google Material Icons](https://github.com/google/material-design-icons) | 刷新图标 |
| [Models.dev](https://github.com/anomalyco/models.dev) | 公开模型信息与参考价格 |

感谢 [UMP40](https://github.com/UMP40) 修复原生运行时与 Google 登录兼容问题，感谢 [BBBEANNN / limbusZhCN](https://github.com/BBBEANNN/limbusZhCN) 提供资源迁移兼容实现和原生运行时修复。

特别感谢 **[AALC / AhabAssistantLimbusCompany](https://github.com/KIYI671/AhabAssistantLimbusCompany)** 的作者和社区。BYBUS 的日常巡航、镜像迷宫策略和编队配置分享参考了 AALC 的设计。
