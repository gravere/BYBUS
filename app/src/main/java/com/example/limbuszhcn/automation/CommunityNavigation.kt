package com.example.limbuszhcn.automation

import java.net.URI
import java.net.URLDecoder

/** Keep translated navigation on a complete document, not a Next.js RSC response. */
internal object CommunityNavigation {
    private const val SOURCE="limbus.eldritchtools.com"
    private const val PROXY="limbus-eldritchtools-com.translate.goog"
    private fun uri(value:String?):URI?=runCatching {
        if(value==null||value.length>8192)return null
        URI(value).takeIf{it.scheme=="https"&&it.rawUserInfo==null&&it.port in listOf(-1,443)}
    }.getOrNull()
    private fun parameter(value:URI,key:String)=value.rawQuery?.split('&')?.firstNotNullOfOrNull {
        runCatching{if(URLDecoder.decode(it.substringBefore('='),"UTF-8")==key)
            URLDecoder.decode(it.substringAfter('=',""),"UTF-8") else null}.getOrNull()
    }
    fun isOriginal(value:String?)=uri(value)?.host==SOURCE
    fun isTranslated(value:String?)=uri(value)?.host==PROXY
    fun supportsReading(value:String?):Boolean {
        val parsed=uri(original(value))?:return false
        return parsed.path.matches(Regex("/builds/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}/?"))
    }
    fun needsTranslation(value:String?)=original(value)!=null&&
        (!isTranslated(value)||uri(value)?.let{parameter(it,"_x_tr_tl")}!="zh-CN")
    fun isPageRuntime(value:String?):Boolean {
        val parsed=uri(value)?:return false
        return parsed.host in setOf(SOURCE,PROXY)&&parsed.path.startsWith("/_next/static/")&&parsed.path.endsWith(".js")
    }
    fun original(value:String?):String? {
        val parsed=uri(value)?:return null
        if(parsed.host !in setOf(SOURCE,PROXY))return null
        val query=parsed.rawQuery?.split('&')?.filterNot {
            runCatching{URLDecoder.decode(it.substringBefore('='),"UTF-8").startsWith("_x_tr_")}.getOrDefault(false)
        }?.filter{it.isNotBlank()}?.joinToString("&").orEmpty()
        return "https://$SOURCE"+parsed.rawPath.ifEmpty{"/"}+
            (if(query.isEmpty())"" else "?$query")+(parsed.rawFragment?.let{"#$it"}?:"")
    }
    fun translated(value:String):String? {
        val parsed=uri(original(value))?:return null
        return "https://$PROXY"+parsed.rawPath+
            "?"+(parsed.rawQuery?.takeIf{it.isNotEmpty()}?.let{"$it&"}?:"")+
            "_x_tr_sl=auto&_x_tr_tl=zh-CN&_x_tr_hl=zh-CN"+(parsed.rawFragment?.let{"#$it"}?:"")
    }
    fun verification(value:String?):Boolean {
        val parsed=uri(value)?:return false
        return parsed.host=="www.google.com"&&parsed.path=="/sorry/index"&&isTranslated(parameter(parsed,"continue"))
    }
    fun allowed(value:String?):Boolean {
        val parsed=uri(value)?:return false
        return original(value)!=null || verification(value) || (parsed.host=="translate.google.com"&&
            parsed.path in setOf("/translate","/website")&&isOriginal(parameter(parsed,"u")))
    }
    // Translated documents are read-only snapshots. React hydration mutates the same
    // text nodes as Google Translate and can crash even before a link is clicked.
    // Only Next's runtime is withheld; server-rendered content, CSS, images, native
    // details/links and Google's translation scripts continue to work.
    val linkScript="""
        (() => {
          if (location.hostname !== '$PROXY' || window.__bybusCommunityLinks) return;
          window.__bybusCommunityLinks = true;
          const disableActions = () => {
            document.querySelectorAll('button, input, textarea, select').forEach(control => {
              control.disabled = true;
              control.title = '网页交互请查看原文';
            });
          };
          disableActions();
          new MutationObserver(disableActions).observe(document.body, {childList: true, subtree: true});
          function source(raw) {
            try {
              const u = new URL(raw, location.href);
              if (u.protocol !== 'https:' || u.username || u.password || (u.port && u.port !== '443') ||
                  !['$SOURCE', '$PROXY'].includes(u.hostname)) return null;
              u.hostname = '$SOURCE';
              for (const key of [...u.searchParams.keys()]) if (key.startsWith('_x_tr_')) u.searchParams.delete(key);
              return u;
            } catch (_) { return null; }
          }
          window.addEventListener('click', event => {
            if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
            const anchor = event.target?.closest?.('a[href]');
            if (!anchor || anchor.hasAttribute('download')) return;
            const next = source(anchor.href), current = source(location.href);
            if (!next || !current) return;
            if (next.pathname === current.pathname && next.search === current.search && next.hash) return;
            next.hostname = '$PROXY';
            next.searchParams.set('_x_tr_sl', 'auto');
            next.searchParams.set('_x_tr_tl', 'zh-CN');
            next.searchParams.set('_x_tr_hl', 'zh-CN');
            event.preventDefault(); event.stopImmediatePropagation();
            location.assign(next.href);
          }, true);
        })();
    """.trimIndent()
}
