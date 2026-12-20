# 完整转换门禁与后续适配路径

## 本次改动范围

本补丁不是“所有 Mod 已兼容”。它修复已经选定便携式换皮路径后，把必需帧、时间轴或粒子修改丢掉仍返回成功的错误。

- 安装包中的必需战斗纹理无法解码、独立纹理尺寸不一致、精灵裁切或遮罩还原失败，整包导入失败。已生成立绘不能使残缺换皮通过。
- 帧清单和时间轴引用闭合校验。不再删除找不到输出帧的时间轴行。
- 帧数/动画数预算不再通过 `take` 悄悄裁掉；无法唯一绑定的多形态动作明确拒绝。
- 配套粒子修改仅在所有变化字节都属于运行时实际还原的标量/坐标字段时转换；曲线模式、其他字段、未知节点、空输出均不能变成一个空 JSON 的“成功补丁”。
- 隐式语言/安装资源分支遇到未知 DLL 不再静默丢弃。不能仅凭文件名 `installer.dll` 或目录名 `python` 判断它可选；需实际来源契约证明。显式 BYBUS/SkinPack 清单仍以声明资源为准，不加载未声明的 private_server 附件。
- 导入沿用现有 staging→校验→提交的事务。失败不更换启用包，也不改原始游戏文件。

## 有边界的适配框架

1. 格式探测：ZIP/7z/UnityFS/`.carra`/`.carra2`/明确 BYBUS manifest。压缩格式不等于 Mod 内容类型。
2. 输入证据：记录原始包 SHA、文件清单、安装/回滚对应关系、平台/Unity 版本；`.carra2` 的 `type_id` 是其原桌面 type-tree 索引，不是通用 classID。
3. 类型化依赖图：从实际入口追踪 prefab→Animator→clip→sprite/atlas→texture/stream，声音事件→bank/stream，文本→字体/UI 引用。组件必需/可选由格式契约判定，不能由 AI 或文件扩展名猜测。
4. Android 输出适配器：可完整沿用的 Android 图保留整图；确有逐字段等价映射的资源可转换；Windows shader、代码插件、未知外链不得伪造可执行性。
5. 覆盖账本：每个输入修改必须对应一个完整输出、明确保留的原资源，或有证据的可选安装器附件；任一必需修改未覆盖则禁止“完整成功”。
6. 原子启用：整包校验依赖、路径冲突和资源预算后才提交下一 generation；失败保留上一 generation。
7. 验证分层：解析/字段一致性 → JVM 导入与运行时路由 → Android 实际解码 → 真实场景 A/B/关闭还原；缺哪层就明确写未验。

## 仍未解决的范围

便携式换皮适配器不是任意 Unity 对象图、任意动画时序、材质 shader 或 DLL 的无损编译器。精灵引用不变但底层纹理/对象图改变、未知外部依赖、动画语义修改等仍需要资源级覆盖账本与相应适配器，本补丁不能把这些宣称为全部兼容。

诊断 #10 的失败/残影没有附包，#4 缺具体复现。代码风险不能直接认作报告者根因。另有 native lease 退役恢复失败风险由另一 owner 跟进。

## 真包说明

- `林庆业换推奴宝.zip`、`狂三（ 安卓）.zip`：完整 Android 外观路径应保留，无源码修改。
- `catherineboatworks.zip`、`10315_LeNoir_Captain_1506.zip`：桌面便携式路径回归。
- 反例使用真实社区包，向最后一个必需纹理解码调用注入失败；零填充解码仅验证结构/路由，不是像素正确或 Android 实机通过。

## 原始格式证据

- https://raw.githubusercontent.com/LEAGUE-OF-NINE/LimbusModLoader/main/compress.py
- https://raw.githubusercontent.com/LEAGUE-OF-NINE/LimbusModLoader/main/patch.py
- https://raw.githubusercontent.com/skyrookcruiser/carra2bundle/master/carra_converter/Program.cs

本门禁仅验证已选择的资源路径不静默缺件。完整 MinMaxCurve、Z 轴初始大小和粒子发射形状位置属于下一份适配补丁；不能把本门禁当作这几个属性已经正常应用。尚未安装到设备或发布。
