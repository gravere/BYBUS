# 中文文字的字体与材质同步

人格卡底栏保留汉化包中的分行、已有显式行高和游戏设置的行距，不再追加 150% 的放大或强制将行距归零。排版差异须对照实际行距而不是只核对译文命中；正文和其他控件不套用人格卡策略。

文字已经命中译文，并不代表最终字形和材质仍然正确。字体资格、主字体、材质、图集和排版必须沿实际刷新入口一起检查。

## 字号与刷新所有权

- 正文和游戏已有自动字号的控件保留原字号策略，不修改自动字号开关或上下限。`fontSizeMax` 是自动适配的搜索上限，不是控件的设计字号；不得用它恢复字号或设置统一的 80% 下限。旧 UI.Text 也保留游戏设置。
- 固定宽度、未启用自动字号的短中文标签有单独的宽度检查：用 TMP 的 `GetPreferredValues(string)` 测量当前中文字体，扣除原有边距后，必要时按实际宽度缩小到原区域内。不扩大字号、不移动相邻数字或面板，不套用页面名或固定中文字号。仅限已证明来源、无富文本/换行的短标签，排除正文、数字、滚动内容和由 `ContentSizeFitter` 接管尺寸的控件；不进行超过原字号一半的压缩。测量接口不完整时不猜测宽度。尺寸变化、控件复用或游戏重新设置字号时重新判断，仅恢复翻译层仍持有的改动。
- 原始战斗结算资源中的 `EXP` 标签宽 66、高 40、字号 50，未启用自动字号，也没有本地化字号配置；经验增量和加号是相邻独立控件。两字中文比英文标签宽，仅保留原字号会压到加号。剧情结算、战斗结算及其他模式的同一类原始资源均需核对，不以面板整体平移修补。参考 [TMP 测量与字号实现](https://github.com/Unity-Technologies/uGUI/blob/main/com.unity.ugui/Runtime/TMP/TMP_Text.cs)。
- 游戏的 `TextSizeByLocalize` 和 `TextMarginByLocalize` 另持有各语言的设计配置。英文启动时，已核对的中文显示须通过原组件的 `UpdateTMP` 使用它已有的日文排版项；不能把英文窄字形的大字号直接套给中文。仅影响该组件已登记的同一 TMP，须核对字段、方法、枚举及配置列表；无对应项、未翻译、纯英文、未知结构或已禁用组件保留游戏处理。回到原文时调用同一组件恢复其真实启动语言，游戏文本语言和翻译匹配不变，不写固定字号或移动整个面板。
- 通行证“生效中”的原始资源是独立 TMP：英文排版 72，日文和韩文 50。此类问题必须同时核对字体选择与本地化排版组件，不能仅以未调用字号 setter、译文命中或描边一致作为验收。普通翻译组件、动态配置更新、恢复原文和组件复用均需回归。
- 换行判断读取控件当前字号和几何尺寸。只管理确实需要的换行与正文截断；每项记录自身写入值。行距由游戏管理，游戏随后改过其他属性时也以游戏的新值为准，复用控件时不恢复首次快照中的旧字号或旧布局。
- 控件高度可能由图标或父布局撑开，不能仅用“高度大于字号的 1.8 倍”把短按钮改成正文。对于原本不换行、无显式分段、非内容自适应高度的短标签，使用 Unity 的 `IPointerClickHandler` 接口确认同节点或最多三层祖先内的交互控件，保留原单行策略。它覆盖游戏派生按钮，不依赖页面名或文案白名单；正文、滚动/分页、显式换行和内容自适应区域沿用其原排版规则。未核实接口或组件 API 时不猜测身份。
- 字号回归必须同时检查换行对自动适配结果的影响，不能仅断言翻译层没有调用字号 setter。镜牢观测按钮的本地原始资源具有约 133×97 的文字布局区域、40 点基础字号和 20–45 自动字号范围；原本单行的文本被打开换行后，会改用多行的大字号。此类尺寸应作为生产排版函数的回归输入，而不是生产代码中的固定尺寸。
- TMP 支持保留空白的换行模式，不能仅保存旧的布尔 `enableWordWrapping` 后用它恢复。优先核对四值 `TextWrappingModes` 契约并使用枚举属性，切换换行时保留空白语义；旧 TMP 才使用布尔属性。滚动、分页和链接文本的流动规则由游戏拥有，不因通用正文判断而重新打开换行。
- TMP 的字体赋值会使网格失效，但不保证重新走文本解析。游戏重新指定字体时，按当前完整译文或该事件组件的有效来源证明重新选择中文字体，并保留最新的游戏字体供复用恢复；不把任意非 ASCII 文本视为译文。
- 事件在公开 `ReadingContent` 完整输入入口建立来源，之后绑定到同一控制器、同一 TMP 实例。该流程内的重新分行只允许显示已验证全文中的连续片段，保留富文本控制标签的约束；不向全局词库登记片段。新输入、Clear 和 OnDisable 结束旧来源，其他组件不能继承。

## 来源与富文本

- 使用完整正式译文、受限格式模板和组件内的已知段落证明来源，不能凭含汉字切换所有文本。
- 游戏追加的 `◆` 列表符号与已有 `•` 列表使用相同的完整条目核对：符号后的整句必须命中正式译文或参数受限的正式模板，每条均通过才切换字体。不能只凭“脑啡肽模块”等局部词语授权其余正文。
- 采光名称还会追加 ` - 5` 一类关卡编号，再与跳过战斗的确认句拼接。仅允许完整已知名称/模板后紧跟 ` - ` 和 1–6 位十进制编号；多行内容须逐行全部核对。组合结果不得进入原子词条缓存或再次作为名称拼接，不改变译文、编号或原有换行。
- 字体目录按正式包的显示字段提取全文，不借用日中配对器的身份消歧规则。重复 ID 或能力编号会使翻译配对保持原文，但不会让正式包中这些中文句子失去字体资格；字体目录本身不授予翻译映射。目录策略变化时必须使旧缓存失效。
- TMP 标签名称不区分大小写，合法的十六进制颜色简写与普通颜色标签都只改变装饰。字体证明应识别这些等价写法，但不改写传入游戏的标签、颜色或正文。
- `noparse` 内部是字面正文，必须原样比较；只允许忽略该区域外部的装饰标签。未知字体、图片、样式宏和额外正文不能凭剥除标签获得身份。
- 游戏的 Ruby 注音组件先测量正文，再把 `<ruby>` 转为定位、字号与偏移标签。仅对三个明确组件的实例 `ReplaceRubyTags(System.String) -> System.String` 核对签名和函数边界，在其测量前准备字体，并沿同一次调用传递完整译文来源。保留游戏的注音和自动排版，不把生成片段登记为通用词条。
- 游戏的 `UI.Utility.TMProStringMatcher` 会把技能、状态和饰品正文加工为链接、图标与高亮样式。仅在输入全文已有译文证明时，沿六个已核对签名的静态格式化方法传递输出身份，包含独立调用的技能标签和状态格式化入口；不改输入、参数、原始输出或标签，不把任意样式宏/图片标签剥除后匹配。否则 `highlight` 变为 `highlightConverted` 或插入状态图标后，全文相等判断会丢失来源，重新出现日中字体混排。纯 `link` 是不改变可见字形的点击区域，可与装饰标签一样用于字体证明归一化，`noparse` 内仍逐字保留。

## 材质与状态切换

- 富文本的 `<material>` 和样式宏不经过控件的材质 setter。只在已接管组件的 `ValidateHtmlTag` 调用内、当前字体确为中文主字体时，转换传入 `MaterialReference.AddMaterialReference` 的文字材质，并同步该次解析的当前材质；字体标签指定的数字字体、sprite 及未接管组件保持原样。入口、静态标志、参数的引用类型及字段类型均须核对。转换沿用 TMP 材质管理器，不改全局样式表或全局资源缓存。每个组件的解析批次最多保留 64 种行内材质，重解析或组件释放时归还租约，防止临时转换被 TMP 回收或长期累计。
- 切到中文主字体时，以 TMP 材质管理器转换游戏当前材质，保留颜色、描边、阴影及关键字，替换中文图集和对应指标。
- 已使用中文字体的组件仍需在文字准备/解析时核对材质。游戏可能原地修改材质，或者通过材质数组、内部方法重设材质，单独拦截两个材质 setter 不够。
- 转换材质保留其源材质的托管引用。刷新时回到该来源检查变化，不把转换结果再次当作日文材质；按实例重新计算材质留边，避免新的描边和阴影被旧网格边界截断。
- 中文图集上的局部材质实例可继续承载游戏的样式修改，但不能覆盖组件保存的原字体材质，避免恢复原字体时绑定中文图集。
- 局部实例的图集已经与中文主字体一致时，直接保留该实例，不再交给后备材质管理器复制。游戏持有的实例必须就是最终绘制所用的实例，否则动画改变了阴影或发光，屏幕仍在使用上一份副本。归还旧的转换材质租约时，保留原字体的恢复材质。
- 不强制全局黑色描边，不改原来的透明度、粗体、禁用态或阴影方向。材质共享使用有引用计数的租约，组件退出后归还；不增加每帧扫描或后台轮询。
- 共用 `TextMeshProMaterialSetter.WriteMaterialProperty()` 更新材质后，按其已核对类型的 `get_Text()` 找到同一个 TMP 组件，对已有中文主字体及恢复记录刷新转换材质和网格留边。变化时还须调用该组件的 `SetVerticesDirty()` 排入实际绘制队列；`UpdateMeshPadding()` 只更新留边和属性标志，不保证空闲 Canvas 会重建网格。覆盖游戏在字体切换前缓存旧材质、随后不重新赋值文字的情况；普通解析入口不能保证收到这种更改。未汉化组件保持原样，中文图集上的游戏实例保持同一引用。入口必须核对所属类、实例/静态标志、非泛型、参数、返回类型和函数空间，签名变化时不挂接。

## 检查方式

回归必须经过生产 `prepare_tmp_text` 入口，并覆盖首次赋值、已汉化组件再次刷新、预设原地改变、绕过单材质 setter 的替换、中文材质实例和组件恢复。直接调用材质转换函数只验证了工具函数，无法证明刷新路径会调用它。

中文材质实例回归还须覆盖不重新解析文字时修改阴影，以及重复读取实例、解析、再次读取的流程。仅在下一次解析后检查材质参数，会把不应发生的复制误判为正确。阴影数值一致也不等于显示尺寸一致；采样点数、图集留边、SDF 比例及实际源材质需单独核对，未采集时不能推断阴影缩放已正确。

有限诊断在原有采样间隔内记录当前与原字体的采样点数、图集留边、实际字号、自动字号和阴影关键字，并对照原材质的阴影参数。新增读取只使用核对返回类型及参数后的 Unity 元数据方法；缺失方法记为未知，不影响文字路径。采光类别覆盖推荐等级、加成、消耗等同页标签，但类别本身不授予译文身份。

完整译文扫描还应包含游戏实际使用的富文本包装、格式参数、逐字/分段、字体字形覆盖及正式包中尚未翻译的内容。纯文本命中率、模拟材质结果和真实游戏画面是不同证据，必须分别记录。

游戏 488 的事件参数接口已从元数据与原始 Il2CppType 数据表核对为
`GetTagMatchedAbChoiceLogString(String, ArgumentForChoice[]) -> String`（静态）。
`String[]` / `Object[]` 不是这个接口，不能用包装函数单测代替实际签名核对。
富文本加工前先按完整原文执行现有翻译，再把同次调用的来源传给加工结果，
避免未经接管的短 getter 返回日文后，先展开状态图标而失去完整原文匹配。
事件目标在原函数测量和创建协程之前准备已验证全文的主字体；段落证明仍只属于
同一组件，不扩展到其他组件或全局词条；自动分行按上文的组件内连续片段规则处理。

单行按钮必须以实际一行高度判定，即使游戏原属性允许换行也应保持横排。
有启用的 `ContentSizeFitter.verticalFit` 的正文则由内容决定高度，初始一行高度
不能当作按钮证据；通过公开组件 API 核对，不用控件名称猜测，也不读取托管偏移。

格式化回归使用生产包装函数，覆盖完整译文、宏变换、链接/图标、嵌套调用及未确认文本；材质回归必须在不调用文字准备/解析的条件下修改源材质，再经游戏共用写入入口检查最终绘制材质及留边。参考 [Unity 的后备材质契约](https://docs.unity3d.com/ja/Packages/com.unity.textmeshpro%403.0/api/TMPro.TMP_MaterialManager.GetFallbackMaterial.html) 和 [TMP 实现](https://github.com/Unity-Technologies/uGUI/tree/7ca0363fd41d8de5f3cbc6121fe9a5acf95c88c6/com.unity.ugui/Runtime/TMP)。

## 中文图集与原材质的尺度

富文本解析后的 `m_currentMaterial` 是托管引用字段。调用
`il2cpp_field_set_value` 时直接传材质对象，不能传局部指针变量的地址；后者会把栈地址
保存在 TMP 对象里，解析返回后的网格生成或动画刷新可能读取失效对象。
回归桩须遵循 Unity `Field::SetValue` 的引用字段语义，并验证解析返回后字段读回的对象
与子网格持有的对象一致，不能用错误的指针解引用桩替实现兜底。
参考 [Unity IL2CPP 字段赋值实现](https://github.com/Unity-Technologies/SimpleUIDemo/blob/master/Tiny3D/Library/DotsRuntimeBuild/artifacts/Stevedore/il2cpp/libil2cpp/vm/Field.cpp)。

游戏 488 安装资源中的 `HigashiOme-Gothic-C-1` 和 `Corporate-Logo-Bold-ver2 SDF`
均使用 34 点采样、5 像素 padding，材质 GradientScale 为 6。中文图集沿用这组尺度，
继续使用零协 Sarasa Gothic SC Bold、4096² 多图集。此前 32 点采样、9 像素 padding
使同一阴影参数对应的字面相对距离增大；复制材质数值并不能保留其实际显示尺度。
不能只检查颜色、字重或材质引用相等，还须核对采样点数、GradientScale 和 TMP 的
ScaleRatio。保留游戏自己的描边/阴影颜色、开关和动态变化，不通过删阴影或统一黑边修补。

## 语言组件归属

### 跨字体材质尺度

34 点中文图集不能直接沿用 51、110、195 点原字体的 SDF 样式尺度。
材质转换须核对源字体图集与源预设，记录源采样点数、GradientScale 和字重参数。
在 TMP 的 `ShaderUtilities.UpdateShaderRatios(Material)` 之后，按源预设的比例公式和
两种字体的 `GradientScale / pointSize` 换算 A/B/C；保持原始描边、阴影、发光参数、
颜色和关键字不变。这样游戏动态修改预设或创建局部实例时仍可沿用原参数含义，
也不会被下一次 `GetPadding` 覆盖。只处理已有中文归属及已核实来源的材质，
主材质与富文本材质共用入口，未知图集不猜测尺度；原字体材质不写入。
关联使用有界弱引用，重算必须幂等，不按页面或语言名选择不同修正系数。

`UtilityUI` 的四类语言字体组件通过其目标 TMP、字体类别和语言提供组件归属。
中文主字体的选择不再依赖完整文字先出现，因而空标签、事件逐字片段和选择顺序
不改变这类组件的字体。数字专用字体保留原样；选中状态的材质、颜色与字号仍由游戏
决定。没有语言组件证明的文本继续使用原有完整译文规则。元数据、共享边界及验证
要求见 [本地化模型与语言字体归属](localized-model-and-font-ownership.md)。

## 材料行与战斗教程

`GrowthIngredientsItem.tmp_name` 与 `tmp_count` 共用标题区域。通过静态方法
`RectTransformUtility.CalculateRelativeRectTransformBounds(Transform, Transform)`
读取实际相对边界，为数量保留宽度；方法绑定须同时检查静态标志，不能以继承查找代替。
名称采用数量的垂直对齐方式，并按两个文本框的边界、缩放和上下边距对齐文字区域中心。
只调整名称，保留数量位置和游戏的自动字号上下限，长名称允许换行；组件复用后恢复原布局。

`TutorialUIManager._descText` 的高度由 `UpdateFaustDescSize` 随正文计算，初始一行高度
不代表单行标签。该正文与 `_popupDescText` 按确切字段识别并允许换行，标题保持原样。
验证须覆盖实际方法绑定、长短名称、数量隐藏、复用恢复和教程正文，另行核对游戏画面。

### E.G.O 被动标题几何诊断

调试字体观察开启后，仅当 `UnitInformationNewPassiveBox._isEgoPassive`
为真，且其 `_passiveNameUI` 的 `UnitInformationSkillNameUI.tmp_skillName`
引用与实际 TMP 实例吻合时收集标题尺寸。战斗的 `SkillAndCoinUI` 和同一
标题组件的其他用途不符合条件。读取在原 TMP 解析或被动卡原布局方法返回后进行；
这些阶段不等于网格绘制已完成。签名或字段不匹配即不启用对应观测，不改变排版。

`ego-passive-heading.log` 单独限额保存绑定状态和有界的几何样本，不受通用字体
日志滚动影响。只记录阶段及数值（字符单位数、范围、矩形、边距、换行等），不记录
标题原文、账号、对象地址或文字哈希。每次游戏启动清除上一次观测，诊断 ZIP 和
调试字体观察可取回该文件。

### E.G.O. passive heading rectangle

For the exact E.G.O. passive box, locate the title row from the text and backplate references;
the serialized `rect_area` can include the passive body and is not the title row. Fit the row
and those two referenced graphics within the same verified bounds, including fixed child
anchors. Keep the anchors themselves unchanged. Before stock lays out another heading,
restore owned child rectangles and then the parent, in reverse fitting order. Preflight measures
the real text at TMP's original maximum and targets the original configured base size, not
that maximum; the actual parent, box, passive body and nearby active sibling boundaries cap
the extension. Stock left edges, margins, text, wrapping and font size limits are kept.
Unexpected topology or actual anchored-size readback disagreeing with the plan fail closed,
with one bounded opt-in geometry receipt. Do not override Unity display or redraw behavior.

Font/material recapture retains the rectangle's restoration ownership. A pooled heading
that returns to untranslated text restores its owned rectangle before its font state is
removed, even when the passive box receives no further layout call. The production capture
path is covered by material-recapture regression checks, not only a geometry mock.
The actual restoration function also has fixed/stretch anchor, stock replacement and partial
setter-failure regressions. Every fitted rectangle is read back; a mismatch rolls back the
whole adjustment rather than leaving a partially resized title.
