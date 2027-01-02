package com.example.limbuszhcn

import com.example.limbuszhcn.container.RuntimeLaunchStatus
import com.example.limbuszhcn.container.DesktopAvailability
import java.util.concurrent.CancellationException

/** Recovery is always initiated by the user. Never replay a paid job, upload,
 * clear storage or assume that an unknown exit means a low-memory kill. */
internal enum class StartAction(val title:String) {
    Retry("重试启动"), Check("重新检测"), Update("游戏更新"), Import("检查游戏"),
    Connect("重新连接"), Return("返回车票"), OriginalText("返回翻译"), Google("检查 Google 账号")
}

internal data class LaunchProblem(
    val id:Long, val title:String, val reason:String, val hint:String,
    val action:StartAction, val historyTime:Long=0L, val networkHelp:Boolean=false, val translationImport:Boolean=false
)

internal object LaunchProblems {
    const val MAX_AGE=86_400_000L
    fun host(time:Long, stalled:Boolean=false, native:Boolean=false):LaunchProblem =
        LaunchProblem(-time,"上次 BYBUS 启动中断",when {
            stalled->"系统记录到首页出现前应用停止响应。"
            native->"系统记录到首页出现前原生组件异常退出。"
            else->"首页还没显示，BYBUS 就意外退出了。"
        },"本次已回到首页。先重新检测游戏和汉化，反复出现时请从这里反馈。",StartAction.Check,time)

    fun recent(time:Long,now:Long,handled:Long)=time>0 && time>handled && time<=now && now-time<=MAX_AGE

    /** A completed handoff or a user's later normal exit is not a launch error. */
    fun interrupted(status:RuntimeLaunchStatus, running:Boolean, now:Long, handled:Long):LaunchProblem? {
        val t=status.startedAtMillis?:return null
        if(running || !recent(t,now,handled))return null
        if(status.googleReturnExit)return LaunchProblem(t,"登录返回后游戏退出",
            "Google 账号选择已返回，游戏进程随后异常退出。",
            "可先在 BYBUS 中检查 Google 账号，再回到游戏选择原账号。已有游戏数据会保留。",StartAction.Google,t)
        if(!status.earlyGameExit)return null
        return LaunchProblem(t,"游戏启动中断","游戏在加载中文前退出，系统记录了信号 9。",
            "请先核对当前游戏来源和版本。已有账号、编队和资源均保留。",StartAction.Update,t)
    }

    fun installation(id:Long,desktop:DesktopAvailability,independent:Boolean):LaunchProblem=when {
        !independent && desktop==DesktopAvailability.Disabled -> LaunchProblem(id,"桌面原版已停用",
            "这台设备上已安装边狱巴士，但游戏处于停用状态。",
            "请在系统设置的应用管理中启用边狱巴士，回来后点「重新检测」。",StartAction.Check)
        !independent && desktop==DesktopAvailability.Unavailable -> LaunchProblem(id,"原版暂时无法读取",
            "系统暂时无法提供完整的安装信息。","请等原版更新或安装完成，再重新检测。已有数据会保留。",StartAction.Check)
        else -> LaunchProblem(id,"启动环境未就绪","容器服务暂时不可用，已保留游戏和数据。",
            "请稍后重新检测，核对设备兼容性与本体版本。",StartAction.Check)
    }

    fun sourceHint(independent:Boolean,current:Long?,desktop:Long?):String? {
        if(!independent || current==null || desktop==null || current<=0 || desktop<=0 || current==desktop)return null
        val rank=if(desktop<current)"桌面原版较旧，请先更新它再考虑切换。" else "可在游戏更新中核对桌面原版后同步。"
        return "当前使用独立副本 b$current，桌面原版为 b$desktop。$rank"
    }

    fun embedded(id:Long,exited:Boolean)=if(exited)
        LaunchProblem(id,"游戏已退出","内嵌画面没有收到游戏进程的回应。",
            "先回到车票重新检测，确认游戏状态后再启动。",StartAction.Return)
        else LaunchProblem(id,"画面连接中断","游戏进程还在，但画面没有更新。",
            "重新连接当前画面不会重开游戏。",StartAction.Connect)

    fun failed(id:Long,step:Int,error:Throwable,originalText:Boolean=false):LaunchProblem? {
        if(error is CancellationException)return null
        // Match only known failure classes. Exception messages can contain
        // package paths, arbitrary URIs or server responses. Never render those here.
        val causes=generateSequence(error){it.cause}.take(8).toList()
        val summary=causes.joinToString(" "){it.message.orEmpty().take(640)}
        fun contains(vararg terms:String)=terms.any{summary.contains(it,ignoreCase=true)}
        val title=when(step){1->"汉化准备失败";2->"游戏启动失败";else->"未能启动游戏"}
        fun issue(cause:String,next:String,action:StartAction=StartAction.Retry)=
            LaunchProblem(id,title,cause,next,if(originalText)StartAction.OriginalText else action)
        return when {
            contains("ENOSPC","空间不足","空间不够","no space left","not enough storage")->
                issue("可用存储空间不足。","腾出空间后重试。无需清除账号或卸载应用。")
            !originalText && contains("没有通过完整校验的本地汉化包","本地汉化未通过完整校验") ->
                issue(if(NetworkPartner.connectionFailed(error)||contains("更新连接失败","网络不可用"))
                    "未能连接汉化源，本机也没有可用的汉化包。" else "暂时没有通过校验的汉化包。",
                    "请检查网络后重试，或导入已下载的 7z、ZIP 汉化包。")
                    .copy(networkHelp=NetworkPartner.connectionFailed(error)||contains("更新连接失败"),translationImport=true)
            NetworkPartner.connectionFailed(error) ->
                issue("网络请求没有完成。","检查网络后重试，已下载的资源会保留。").copy(networkHelp=true)
            contains("网络不可用","无法连接","下载超时") ->
                issue("网络请求没有完成。","检查网络后重试，已下载的资源会保留。")
            contains("桌面原版已停用")->installation(id,DesktopAvailability.Disabled,false)
            contains("暂时无法读取原版安装信息")->installation(id,DesktopAvailability.Unavailable,false)
            contains("已找到桌面原版")->issue("可以读取桌面原版文件，暂时无法跟随系统。",
                "在「游戏更新」里选择「从桌面创建副本」，无需重新下载。",StartAction.Import)
            contains("由系统归档")->issue("桌面原版已归档。","点桌面游戏图标恢复原版，或导入独立安装包。",StartAction.Import)
            contains("未检测到","未安装","未导入","没有可用的游戏","找不到原版","缺少分包","当前系统空间未找到")->
                issue("没有找到完整的游戏本体。","检查桌面原版，或在独立模式下选择完整的安装包。",StartAction.Import)
            contains("签名","校验未通过","不兼容","游戏版本","ABI","未适配","暂不支持","架构不匹配")->
                issue("游戏版本、来源或兼容性检查未通过。","在游戏更新中检查当前来源，使用兼容的原版安装包。",StartAction.Update)
            contains("信号 9","signal 9")->issue("游戏在启动时退出，系统记录了信号 9。",
                "请先核对当前游戏来源和版本。无需清除数据或反复重试。",StartAction.Update)
            contains("未及时打开","启动超时","timed out")->
                issue("等待游戏打开超时。","先确认游戏是否已经打开，重试时会先尝试返回原进程。")
            contains("权限","permission denied")->
                issue("启动时没有获得所需的访问权限。","核对游戏来源和文件访问授权，完成后再试。",StartAction.Check)
            step==1 || contains("汉化","字体","索引")->
                issue("汉化文件或索引没有准备完成。","先检查汉化来源。仍然失败时可修复汉化与启动文件。")
            step==2 || contains("容器","初始化")->
                issue("未能完成游戏进程的启动。","先重试启动。反复出现时可检查游戏版本，或提交反馈。")
            else->issue("启动前检查未完成。","先重新检测本体和汉化。详情可以在车票下方查看。")
        }
    }
}
