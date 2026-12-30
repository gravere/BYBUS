package com.example.limbuszhcn

/** Safe, read-only starting points. Deep editors that need a selected team or
 * an unlocked feature start at their real entry, without inventing an account,
 * spending a resource, changing a switch, or dismissing a pending choice. */
internal object GuideRoutes {
    // No game surface exists until the user launches it. Teach the real
    // switches here and reserve the game controls for their live windows.
    private val ticket=listOf(
        listOf("竖屏启动","横屏内嵌启动"),
        listOf("巡航启动","设置与工具"),
        listOf("车票启动键","返回游戏","启动游戏"))
    fun beforeLaunch(key:String)=when(key) {
        "game"->listOf("打开这张纸条，游戏会留在 BYBUS 首页。平板上叫“内嵌”。",
            "只想玩游戏时，保持巡航启动关闭。也可以等进入游戏再从画面下方开始巡航。",
            "用这个按钮启动。游戏出现后，点画面下方的书本可以跟着认识每个控制键。")
        "floating"->listOf("关闭竖屏或内嵌启动，就会直接进入全屏游戏。已在内嵌画面时也可点全屏。",
            "第一次使用请从设置启用巡航并允许悬浮窗。只有想随游戏一起运行任务时，才要打开巡航启动。",
            "启动后点悬浮窗的更多，再点书本。教程会直接标出收起、开始巡航和缩小到首页的位置。")
        else->null
    }
    fun ticketStep(step:Int)=ticket[step]

    val panels=buildMap {
        for(id in listOf("tools","accounts","game-accounts","google","status","error","updates","game-orientation",
            "desktop-icon","maintenance","portal","feedback","resource-preparation","app-update","repair","clear-data",
            "about","network-partner","translation","project","coverage","ai-translation","ai-entries","ai-base-update","mods"))put(id,id)
        put("background","accounts")
        put("migration","maintenance")
        put("local-source","translation")
        put("ai-key","ai-translation")
        put("ai-price","ai-translation")
        put("music","mods")
        put("fonts","mods")
    }
    fun workspace(entry:GuideEntry)=when {
        entry.key=="run"->2
        entry.group=="战斗领航"->3
        entry.group=="镜像迷宫" || entry.key in setOf("teams","discover","team-edit","bench","gear","order",
            "team-import","team-share","backup","team-task","opening")->1
        else->0
    }

    fun entryLabels(page:GuideEntry):List<String> = when(page.key) {
        "home","game","floating"->listOf("竖屏启动","横屏内嵌启动","实时游戏画面","全屏","启动游戏")
        "quick"->listOf("自选快速页面","展开快速页面","快速页面","启动")
        "portal","feedback"->listOf("昵称或邮箱","邮箱","登录账号","问题反馈","我的记录")
        "status","error"->listOf("游戏与汉化","重新检测","游戏更新与安装")
        "updates"->listOf("运行方式","独立副本","更新渠道")
        "app-update"->listOf("检查应用更新","当前版本")
        "network-partner"->listOf("联动标识","外星仔加速器","网络加速")
        "migration"->listOf("数据迁移","迁入","迁出")
        "background"->listOf("后台运行","电池优化")
        "music","fonts","mods"->listOf("背景音乐","Mod","导入","Mod 与音乐","启用 Mod")
        "local-source"->listOf("导入汉化包","来源")
        "ai-key","ai-price","ai-entries","ai-base-update"->listOf("服务地址","获取模型","AI","模型","重新读取条目")
        "gear","order","team-edit","bench","opening"->listOf("阵容","修改","我的队伍","队伍")
        "rule","condition","actor","scene","team-helm"->listOf("执行者","新建规则","选招规则","战斗场景","领航")
        "ego","ego-packs"->listOf("添加规则","指定 E.G.O","E.G.O","领航")
        "guard-plan"->listOf("回合守备","守备计划","守备")
        "branches"->listOf("金枝能力","使用回合","金枝","选招规则")
        "rule-share","helm-advanced"->listOf("进阶","分享","导入规则","选招规则")
        else->when(page.group) {
            "战斗领航"->listOf("战斗场景","选招规则","领航")
            "镜像迷宫"->listOf("路线与饰品","迷宫","修改","我的队伍","队伍")
            "巡航与编队"->when(workspace(page)){
                1->listOf("我的队伍","队伍")
                2->listOf("当前任务","状态")
                else->listOf("快捷任务","任务")
            }
            else->emptyList()
        }
    }

    fun instruction(page:GuideEntry,step:Int,label:String?):String {
        val specific=when(page.key) {
            "quick"->when(label){
                "添加cruise","添加translation"->"点一个功能加入快速页，再点一次取消。未勾选的页面仍可从设置里打开。"
                "确认快速页"->"点完成保存。新添加的页面会直接打开，之后可左右滑动切换。"
                else->null
            }
            "feedback"->when(label){
                "昵称或邮箱","邮箱"->if(step==0)"需要先登录官网账号。这里填昵称或邮箱，不用填游戏账号。"
                    else "登录后，点“我的记录”查看进度或在 24 小时内撤回上传。"
                "登录账号","注册并登录"->"先完成登录。提交故障时再核对设备信息和问题描述，上传前会显示诊断包提示。"
                else->null
            }
            "portal"->when(label){
                "当前社区账号"->"这里是当前登录的 BYBUS 账号，和游戏档案分别管理。"
                "退出登录"->"要换另一个官网账号，可以从这里退出，不会退出游戏账号。"
                else->null
            }
            "music"->if(step>0 && label=="音乐总开关")"先启用背景音乐，随后在启动页或大厅音乐卡片里添加歌曲。教程不会打开开关。" else null
            "mods"->if(step>0 && label=="Mod 总开关")"启用后才显示分类和导入按钮。这里只定位，不会替你启用 Mod。" else null
            "ai-key"->when(label){
                "API Key"->"填入自己的密钥后，下方才会出现保存密钥。不要把密钥贴进反馈或截图。"
                "保存密钥"->"点保存密钥，为这组服务和模型起名。"
                "切换密钥"->"在这里切换已保存的服务。删除本地记录不会注销服务商账号。"
                else->null
            }
            "ai-entries"->when(label){
                "下载游戏原文"->"当前还没有可选条目。先准备原文，再按分类勾选要翻译的内容。"
                "重新读取条目"->"点这里重新读取条目。列表出现后，先勾选少量原文再翻译。"
                else->null
            }
            "coverage"->if(step==2 && label!="设置 AI 翻译")"有未覆盖的条目时，检查结果旁会出现 AI 翻译入口。检查不会发起翻译。" else null
            "ai-base-update"->if(step>0 && label in setOf("检查原包更新","同步原包译文"))
                "先检查原包更新。发现变动后，逐条核对新旧译文再决定是否同步。" else null
            "local-source"->if(step==1 && label=="添加")"在这里添加本地汉化包。选择文件后先看导入预览，再决定是否使用。" else null
            else->null
        }
        return specific?:page.steps[step]
    }

    fun directions(page:GuideEntry):String=when(page.key) {
        "game","floating"->"先从车票进入游戏，再打开画面控制。"
        "rule","actor","condition"->"选招规则 → 新建规则"
        "branches"->"领航 → 金枝 → 选择能力"
        "ego","ego-packs"->"领航 → E.G.O → 添加规则"
        "guard-plan"->"领航 → 守备 → 回合守备"
        "helm-advanced","rule-share"->"领航 → 进阶"
        "portal","feedback"->"登录后，账号页会显示反馈入口和记录。"
        "game-accounts"->"在账号列表中选择一个未使用的档案。"
        "app-update"->"有可用版本时，这里会出现下载按钮。"
        "migration"->"维护与关于 → 数据迁移"
        "background"->"账号与后台 → 后台运行"
        "local-source"->"汉化中心 → 来源 → 导入汉化包"
        "fonts","music"->"Mod 与音乐 → "+page.title
        else->when(page.group){
            "镜像迷宫"->"队伍 → 修改 → 迷宫 → "+page.title
            "战斗领航"->"领航 → "+page.title
            "巡航与编队"->(if(workspace(page)==1)"队伍" else if(workspace(page)==2)"状态" else "任务")+" → "+page.title
            else->page.group+" → "+page.title
        }
    }
}
