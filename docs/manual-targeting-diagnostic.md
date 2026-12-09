# 区分手动选技能和指定敌人

[最新报告](https://github.com/gravere/BYBUS/issues/110#issuecomment-7550535615) 澄清：技能本身可以拖动，但采光多敌关不能将技能分配给具体敌人；首领关可以指定。报告此前还提供了主线 8-28。最新 b295 诊断的 12 条手势均被游戏视图处理、无中途取消、无坐标重映射。游戏视图与缓冲区均为 2362×1080，100% 原分辨率，巡航未开启。仅表示事件到达游戏视图，不证明某次拖拽选中了目标，也没有捕获当次所在关卡或战斗类型。

[8-28 的游戏数据镜像](https://soshage.com/limbus/stage/10828) 内嵌关卡类型为 `Normal`。对照同一份数据的 [8-30](https://soshage.com/limbus/stage/10830) 和 [8-32](https://soshage.com/limbus/stage/10832)，其类型为 `Abnormality`。当前 BYBUS 原生战斗观察也通过游戏的 `IsAbnormalityBattle` 区分，而不是按敌人的数量区分。普通战斗由技能连线及原版规则决定进攻目标；集中战斗才允许把技能拖到具体敌方技能槽。因此 8-28 不能指定敌人符合原版行为，和此前修复的降分辨率触控坐标问题不同。不改手势或强制开放选敌。本次诊断不能确定用户提到的所有采光关是否都是普通战斗；如果集中战斗也存在槽位无法接收拖拽，仍需同关同波次对照原版与 BYBUS。

## 平板复验：经验采光第 3 关

1.1 本地测试版，巡航待命，保持原画面设置；只进入经验采光第 3 关一次。首波 5 个小怪。直接拖向另一只敌人的槽位不能指定目标；沿底部技能槽连线可正常选中技能，重复拖向另一只敌人未改变原版分配的目标。未启动回合，放弃战斗后模块仍是 87，未领取奖励。未测试 8-28；该结果不覆盖集中战斗或报告者未注明的其他采光关卡。

## 原版对照：经验采光第 3 关

原版数据镜像的 [采光入口表](https://github.com/PGGB/limbus-company-data/blob/b0f287a930a9db24c036d438347dd5e353d24563/Assets/Resources_moved/StaticData/static-data/exp-dungeon/exp-dungeon-01.json) 将经验采光第 3 关映射到战斗编号 3、费用 2 模块。[战斗表](https://github.com/PGGB/limbus-company-data/blob/b0f287a930a9db24c036d438347dd5e353d24563/Assets/Resources_moved/StaticData/static-data/battle-exp-dungeon/battle-exp-dungeon-01.json) 标为 Normal、Lv.28、首波 5 个单位，对得上平板的关卡编号、等级、费用和首波数量。[原版教程文本](https://github.com/PGGB/limbus-company-data/blob/b0f287a930a9db24c036d438347dd5e353d24563/Assets/Resources_moved/Localize/en/EN_TutorialDesc.json) 分别在 tutorial_101_02 教底部连线、在 tutorial_1001_03 教拖到异想体技能槽。

因此不能把普通采光的自动分配目标当作 BYBUS 手势回归，不改游戏战斗规则。#110 报告未提供具体采光编号/波次；另一场集中战斗中合法技能槽若在相同布局下只在 BYBUS 无法选中，应单独复现并排查。手势诊断的 handled 只表示游戏窗口处理了事件，不是最终锁定目标的凭证。
