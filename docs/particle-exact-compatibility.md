# 桌面粒子常量的精确适配

这是完整导入检查之后的一条窄适配路径，不是通用 Unity 包转换器。

## 支持的内容

`particle_exact_v1` 只处理原始包与替换包中可以逐字节对齐的 ParticleSystem 与 Transform 改动：

- InitialModule 的 startSize、startSizeY、startSizeZ：保留 minMaxState、scalar、minScalar。
- 同时检查原始 startSize3D，不把未启用三维尺寸的源包擅自改成三维。
- ShapeModule.m_Position 和 Transform.m_LocalPosition 分开处理，不互相替代。
- public MinMaxCurve 模式只支持 Constant 0 和 TwoConstants 3。曲线、关键帧、切线或其他未知字段发生变化时拒绝整个导入，而不是压平成常数。

尺寸是 Unity 粒子尺寸，不是旧样式的缩放倍率。新协议单独限制尺寸在 0–256、坐标在 −64–64，两端分别校验；256 是本适配协议的安全上限，不是 Unity 的最大值。真实样包的 95→190 不再被旧 64 倍范围误拒。极值、非有限数、不明确的路径和重复节点仍会拒绝。正负零保留在传输和原生回读比较中。

导入完成前还核对完整节点声明与实际运行协议，不允许节点数限制、非法作用范围或同名路径歧义悄悄丢掉必需节点。两个作者对象若用了同一个完整层级名，只有各自独立推导的**全部**字段和原始、替换值都相同才可共用规则；不把不同对象的修改拼成一条规则。 验证的是原版和替换包的**全体**变换与粒子组件，不只看有修改的记录：按原生一致的 `(Clone)` 规则和分隔符边界核对路径末段，命中任何未被作者指定修改的同名对象就阻止转换。如果另一份原始或替换资源也能匹配该路径，同样阻止整包；没有配对数据也不能据此证明排他。

## Android 应用与恢复

原生端只调用 MainModule、MinMaxCurve、ShapeModule 和 Transform 的固定公共属性。先检查同节点全部原始值与方法，再写入、逐项回读；所有 setter 完成后再整体检查每个字段与未写入的三维尺寸守卫。逐项回读均通过并不代表最后一个 setter 没有改变之前的字段。失败时反向恢复，全部 undo 完成后再检查已恢复值。回读结果若既非原值也非请求值，归属不明，仅保留待核对的观察，不强写；关闭 Mod 或暂停绘制仍继续核对。

这是**单节点事务**，不是全包运行时事务。立绘和其他已匹配节点可能已经生效，另一粒子节点仍被拒绝。界面分开显示待观测、被拒绝和待还原，不再把零拒绝、资源已导入或一般立绘回执当作全包验收。回执绑定读取时的选用代次，旧代不能被重新盖上当前代次。

## 真实样包边界

原包 `10315_LeNoir_Captain_1506.zip` 的 SHA-256：

`6555483906c044a9d78b1bbcf595c5eb744702df52bdb048e05a62514966bfac`

本轮用原始档案和已核对 SHA-256 的两份 b511 Android 原版资源，逐对象证明两份伴随 CAB 的 58 个改动记录，得到 46 个层级规则、182 个协议字段。其中两条路径各有两个原始 GameObject，同一路径的对象各自需要完全相同的规则；主机逐个核对，原生回执仍按已观察的规则计数，不能将它理解为所有实例都在设备上出现并应用过。 两份伴随资源的 Windows 原版、作者替换版及 b511 Android 原版均证明命中集合等于作者改动对象；不同伴随 CAB，以及同包主外观的三份资源，都没有冒领另一份的路径。测试还把一个同名对象的改动还原为原始字节，复现旧版接受、新版拒绝。所述排他证明不涵盖包外动态加载对象。

同一原档的**主外观仍然不兼容**：含新增的 `Fx_Hammer_1_S9 (1)`，当前完整包闸门拒绝导入。伴随 CAB 独立读回或协议回放均不授权裁成战斗帧后启用。以前能得到的 40 个帧和一份样式是有丢项的旧路径，不计完整包成功。此验收未删改或重打包原始档案。

## 验收

JVM 测试：`ParticleExactCompatibilityTest`、`LeNoirCompanionWireReplayTest`、`ModEffectsReceiptTest`、`SkinEffectsTest`。真实包测试需要 `BYBUS_LENOIR_PACK`。独立取证还需让 `BYBUS_LENOIR_ANDROID_STOCK` 指向已核对的 b511 资源根；`BYBUS_LENOIR_WIRE_OUT` 可选填一个尚不存在的本地 TSV 文件。该文件包含 `SkinRuntime` 实际协议以及从原始 Android 和作者对象独立读出的浮点期望值，不是安装包。

原生测试由 `scripts/native-particle-exact-tests.py` 抽取实际解析器与事务实现，用 C++17 主机编译。把该 TSV 传给测试二进制，可逐字段回放提交、最终回读、反向复原和错误原值拒绝。属性容器是主机桩，不证明 Android IL2CPP 公共方法绑定、实际 Prefab 出现场景或渲染效果。

真机验收必须使用拥有对应人格的账号、匹配的游戏资源，分别检查：

1. 新触发对应技能，观察新生成粒子的大小、形状位置和父节点位置。不能用已经生成的旧粒子判断参数是否生效。
2. 在原始 startSize3D 设置下回读 X/Y/Z；普通 billboard 没有可见 Z 尺寸，不能仅凭截图确认这一轴。
3. 同场 A→B→关闭的恢复；setter 或 getter 失败时回执应保持未完成，不提前显示已关闭。
4. 缺少原始缓存、API 或精确源值时明确拒绝，不能把资源下载或参数回读当作像素验收。

公共 API 依据：[Unity 粒子模式枚举](https://github.com/Unity-Technologies/UnityCsReference/blob/master/Modules/ParticleSystem/Managed/ParticleSystemEnums.cs)、[Unity 粒子模块属性](https://github.com/Unity-Technologies/UnityCsReference/blob/master/Modules/ParticleSystem/ScriptBindings/ParticleSystemModules.bindings.cs)、[startSizeX 说明](https://docs.unity3d.com/6000.0/Documentation/ScriptReference/ParticleSystem.MainModule-startSizeX.html)。实现使用这些公共接口，不复制 Unity 私有结构体布局。
