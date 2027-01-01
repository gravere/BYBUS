package com.example.limbuszhcn

import com.example.limbuszhcn.selfupdate.AppUpdateStorageException
import com.example.limbuszhcn.selfupdate.UpdateHttpException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException
import javax.net.ssl.SSLException

/** A single, user-opened destination. Never put the URL or any partner text in
 * failure logs, download requests, account data, or the game's network stack. */
internal object NetworkPartner {
    const val PAGE = "network-partner"
    const val NAME = "外星仔加速器"
    const val URL = "https://www.et001.com/"
    const val NODE = "在本地游戏选「边狱公司 国际服」。"
    const val LAUNCH = "选节点加速，再点「滑动玩游戏」。"
    const val RETURN = "选「汉化包启动」，打开 BYBUS。"
    val steps = listOf(NODE, LAUNCH, RETURN)

    // An interrupted process, a detached display, a rejected request or a
    // failed integrity check must keep its own recovery path.
    fun connectionFailed(error: Throwable): Boolean {
        val causes = generateSequence(error) { it.cause }.take(8).toList()
        if (causes.any { it is CancellationException || it is SSLException || it is SecurityException ||
                it is AppUpdateStorageException }) return false
        causes.filterIsInstance<UpdateHttpException>().firstOrNull()?.let {
            return it.retryAfterMillis <= 0 && it.status in setOf(408, 502, 504)
        }
        return causes.any { cause ->
            when (cause) {
                is UnknownHostException, is SocketTimeoutException, is ConnectException, is NoRouteToHostException -> true
                is SocketException -> listOf("connection reset", "network is unreachable", "connection refused",
                    "software caused connection abort", "failed to connect").any {
                    cause.message.orEmpty().contains(it, ignoreCase = true)
                }
                else -> listOf("网络不可用", "网络连接失败", "网络连接超时", "无法连接服务器",
                    "下载超时", "请求超时", "无法解析域名").any { cause.message.orEmpty().startsWith(it) }
            }
        }
    }
}

internal enum class PartnerTip(val text: String) {
    Download("下载慢或失败？外星仔已支持 BYBUS 加速。"),
    Connection("网络不稳定时，可试试外星仔的 BYBUS 加速。"),
    Manual("用外星仔加速 BYBUS")
}
