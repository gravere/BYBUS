package com.example.limbuszhcn.automation

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.os.Bundle
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import org.json.JSONObject
import java.io.File

/** The public community remains in-app; copying a valid formation opens an explicit native import. */
class CommunityTeamsActivity : ComponentActivity() {
    private var browser: WebView? = null
    private var candidate by mutableStateOf<String?>(null)
    private var progress by mutableFloatStateOf(0f)
    private var failure by mutableStateOf<String?>(null)
    private var imported by mutableStateOf(false)
    private var translated by mutableStateOf(false)
    @Volatile private var translationDocument=false
    private var originalPage by mutableStateOf("https://limbus.eldritchtools.com/builds")
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java) }
    private val copied = ClipboardManager.OnPrimaryClipChangedListener {
        // Listen only while this page is open; never inspect an existing clipboard on entry.
        if (hasWindowFocus() && allowed(browser?.url)) {
            clipboard.primaryClip?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.text?.let {
                if (it.length <= 8192) offerFormation(it.toString().trim())
            }
        }
    }

    override fun onResume() { super.onResume(); clipboard.addPrimaryClipChangedListener(copied) }
    override fun onPause() { clipboard.removePrimaryClipChangedListener(copied); super.onPause() }

    private fun offerFormation(value: String) {
        if (value.length in 1..8192 && allowed(browser?.url) &&
            runCatching { FormationCode.read(value) is FormationRead.Known }.getOrDefault(false)) candidate = value
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.CRUISE_AVAILABLE) { finish(); return }
        enableEdgeToEdge()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        setContent { LimbusZhCNTheme {
            BackHandler { if (browser?.canGoBack() == true) browser?.goBack() else finish() }
            Surface(color = C.Background) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                        CruiseHeader("队伍详情", { finish() }) {
                            ActionIconButton(Glyph.Refresh, "重新加载", { failure = null
                                browser?.loadUrl(if(translated)CommunityNavigation.translated(originalPage)?:originalPage else originalPage) })
                        }
                        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if(translated)"中文阅读" else "Limbus Company Tools", style = MaterialTheme.typography.labelLarge,
                                color = C.Muted, modifier = Modifier.weight(1f))
                            if (translated || CommunityNavigation.supportsReading(originalPage)) TextButton({
                                if(!translated) {
                                    browser?.url?.takeIf(::originalAllowed)?.let{originalPage=it}
                                    translated=true
                                    translationDocument=true
                                    browser?.loadUrl(CommunityNavigation.translated(originalPage)?:originalPage)
                                } else {translated=false;translationDocument=false;browser?.loadUrl(originalPage)}
                            }){Text(if(translated)"查看原文" else "Google 翻译")}
                        }
                    }
                    if (progress < 1f && failure == null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    failure?.let { Text(it, color = C.Error, modifier = Modifier.padding(20.dp)) }
                    AndroidView(factory = { createBrowser() }, modifier = Modifier.weight(1f).fillMaxWidth())
                }
                candidate?.let { code ->
                    BybusDialog(onDismissRequest = { candidate = null }, title = { Text("保存这支队伍？") },
                        text = { Text("保存到「我的队伍」后即可选择使用。编队码不包含任务次数或路线策略。") },
                        confirmButton = { TextButton(onClick = { importCode(code) }) { Text("保存并选用") } },
                        dismissButton = { TextButton(onClick = { candidate = null }) { Text("取消") } })
                }
                if (imported) BybusDialog(onDismissRequest = { imported = false }, title = { Text("已保存到我的队伍") },
                    confirmButton = { TextButton(onClick = { finish() }) { Text("查看队伍") } },
                    dismissButton = { TextButton(onClick = { imported = false }) { Text("继续浏览") } })
            }
        } }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createBrowser(): WebView = WebView(this).apply {
        browser = this
        settings.javaScriptEnabled = true; settings.domStorageEnabled = true
        settings.useWideViewPort = true; settings.loadWithOverviewMode = true
        settings.allowFileAccess = false; settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.setSupportMultipleWindows(false)
        settings.mediaPlaybackRequiresUserGesture = true
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, value: Int) { this@CommunityTeamsActivity.progress = value / 100f }
        }
        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                if(CommunityNavigation.original(url)!=null)translationDocument=CommunityNavigation.isTranslated(url)
                CommunityNavigation.original(url)?.let{originalPage=it}
                failure = if (googleVerification(url)) "Google 翻译暂时受限，可查看原文或稍后重试" else null
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if(!request.isForMainFrame)return false
                val permitted=allowed(request.url.toString())
                val source=CommunityNavigation.original(request.url.toString())
                if(permitted&&translated&&source!=null&&!CommunityNavigation.supportsReading(source)) {
                    // Profiles/search need their client runtime; do not strand them in a read-only loading state.
                    translated=false;translationDocument=false
                    view.loadUrl(source);return true
                }
                if(permitted&&translated&&CommunityNavigation.needsTranslation(request.url.toString())) {
                    val target=CommunityNavigation.translated(request.url.toString())
                    if(target!=null&&target!=request.url.toString()) { view.loadUrl(target);return true }
                }
                if(!permitted) {
                    failure="此链接不属于队伍社区"
                    if(BuildConfig.BUILD_TYPE=="debug")android.util.Log.i("BybusCommunity","blocked ${request.url.scheme}://${request.url.host}${request.url.path}")
                }
                return !permitted
            }
            override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse? {
                if(translationDocument&&!request.isForMainFrame&&CommunityNavigation.isPageRuntime(request.url.toString()))
                    return WebResourceResponse("application/javascript","UTF-8",java.io.ByteArrayInputStream(ByteArray(0)))
                return super.shouldInterceptRequest(view,request)
            }
            override fun onPageFinished(view: WebView, url: String) {
                CommunityNavigation.original(url)?.let{originalPage=it;translated=CommunityNavigation.isTranslated(url)}
                installNavigation(view,url)
            }
            override fun onPageCommitVisible(view:WebView,url:String) {installNavigation(view,url)}
            override fun doUpdateVisitedHistory(view:WebView,url:String,isReload:Boolean) {
                CommunityNavigation.original(url)?.let{originalPage=it}
                // A client-side route may drop the Google translation parameters.
                if(translated&&CommunityNavigation.isTranslated(url)&&CommunityNavigation.needsTranslation(url)) {
                    val target=CommunityNavigation.translated(url)
                    if(target!=null&&target!=url)view.post{if(view.url==url)view.loadUrl(target)}
                }
            }
            override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:WebResourceResponse) {
                if(request.isForMainFrame)failure=if(translated)"Google 翻译暂时不可用，可查看原文或重试" else "社区暂时无法加载，请重试"
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) failure = "社区暂时无法加载，请稍后重试"
            }
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
                handler.cancel(); failure = "无法验证社区的安全连接"
            }
        }
        val start = intent.getStringExtra("url")?.takeIf(::originalAllowed) ?: TeamDiscovery.builds("", "", TeamDiscovery.Order.Active)
        originalPage=start
        loadUrl(start)
    }

    private fun installNavigation(view:WebView,url:String) {
        if(CommunityNavigation.isTranslated(url))view.evaluateJavascript(CommunityNavigation.linkScript,null)
    }
    private fun allowed(url:String?)=CommunityNavigation.allowed(url)
    private fun googleVerification(url:String?)=CommunityNavigation.verification(url)
    private fun originalAllowed(url:String?)=CommunityNavigation.isOriginal(url)

    private fun importCode(code: String) {
        runCatching {
            val name = browser?.title?.substringBefore(" | ")?.trim()?.take(100).orEmpty().ifBlank { "社区队伍" }
            val value = AalcImportResult(AalcImportKind.TeamCode, JSONObject().put("team_code", code)
                .put("use_team_code", true).put("remark_name", name), emptyList(), 1)
            val profile = AutomationStore(File(filesDir, "automation")).import(value)
            CruiseSettings(this).selected = profile.id
        }.onSuccess { candidate = null; imported = true }.onFailure { failure = "保存队伍失败，请重试"; candidate = null }
    }

    override fun onDestroy() {
        browser?.apply { stopLoading(); destroy() }; browser = null
        super.onDestroy()
    }
}
