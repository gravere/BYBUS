package com.example.limbuszhcn.automation

import android.content.Context
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** The server transports the same bounded ASCII document as offline sharing.
 * Only deliberate UI actions call this adapter. Files and local parsers never fetch URLs. */
internal enum class ShortShareKind(val key:String, val title:String, val limit:Int=AalcImport.MAX_BYTES) {
    Team("team","队伍配置"), Theme("theme","主题权重"),
    Events("events","事件规则",CruiseEventShare.MAX_LENGTH), Helm("helm","领航规则",SmartRuleShare.MAX_LENGTH);

    fun accepts(code:String):Boolean {
        if(code.length !in 1..limit) return false
        val prefix=code.substringBefore(':')
        val valid=when(this) {
            Team, Theme -> prefix in listOf("BYBUS3","BYBUS4","BYBUS5")
            Events -> prefix in listOf("BYBUS-E1","BYBUS-E2","BYBUS-E3")
            Helm -> prefix in listOf("BYBUS-P1","BYBUS-P2","BYBUS-P3")
        }
        val payload=code.substringAfter(':',"")
        return valid && payload.length>=12 && payload.length%4!=1 &&
            payload.all { it in '0'..'9'||it in 'a'..'z'||it in 'A'..'Z'||it=='+'||it=='/' }
    }
}

/** Keys cover the full portable document, including the team, task and policy.
 * Device slots, timestamps and other local state never enter the export. */
internal interface PublishedCodes {
    fun get(key:String):String?
    fun save(key:String,id:String)
}

internal class CruiseOnlineShare(
    private val published:PublishedCodes? = null,
    private val post:(String,String,Int)->JSONObject = ::postShortCode
) {
    companion object {
        // Different dialogs (including a recreated Activity) may publish the same document.
        private val locks=Array(16){Any()}

        fun local(context:Context):CruiseOnlineShare {
            val store=context.applicationContext.getSharedPreferences("cruise_published_v1",Context.MODE_PRIVATE)
            return CruiseOnlineShare(object:PublishedCodes {
                override fun get(key:String)=store.getString(key,null)
                override fun save(key:String,id:String) {
                    // Runs on IO. Finish saving before returning the code to the dialog.
                    store.edit().putString(key,id).commit()
                }
            })
        }

        private fun keyFor(kind:ShortShareKind,ascii:String):String {
            // Hash the lossless document rather than a profile ID or its current compression.
            val decoded=when(kind) {
                ShortShareKind.Team, ShortShareKind.Theme -> requireNotNull(CruiseShareCode.decode(ascii))
                ShortShareKind.Events -> CruiseShareCode.decodeEvents(ascii).toByteArray()
                ShortShareKind.Helm -> CruiseShareCode.decodeRules(ascii).toByteArray()
            }
            val digest=MessageDigest.getInstance("SHA-256").digest(decoded)
            return kind.key+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }
        private val token = Regex("[0-9A-HJKMNP-TV-Z]{12}")
        fun isOnline(text:String):Boolean = text.trimStart().removePrefix("\uFEFF").trimStart().startsWith("BB-",true)

        fun id(text:String):String {
            require(isOnline(text) && text.length<=64) { "请粘贴以 BB- 开头的完整短码" }
            val raw=text.trim().removePrefix("\uFEFF").trim().drop(3)
                .filterNot { it.isWhitespace() || it=='\u200B' }.uppercase(Locale.ROOT)
            val joined=raw.replace("-","")
            require(token.matches(joined) && (raw==joined || raw==joined.chunked(4).joinToString("-"))) {
                "短码应为 BB- 加三组四位字符，请检查是否复制完整"
            }
            return joined
        }
    }

    fun publish(kind:ShortShareKind, ascii:String):String {
        require(kind.accepts(ascii)) { "请检查配置内容或改用离线文件" }
        val store=published ?: return display(create(kind,ascii))
        val key=keyFor(kind,ascii)
        return synchronized(locks[key.hashCode() and (locks.size-1)]) {
            val known=store.get(key)
            if(known!=null && token.matches(known)) return@synchronized display(known)
            val id=create(kind,ascii)
            store.save(key,id)
            display(id)
        }
    }

    private fun display(id:String)="BB-"+id.chunked(4).joinToString("-")

    private fun create(kind:ShortShareKind,ascii:String):String {
        // The wire format permits only base64 and the fixed BYBUS prefix.
        val body="""{"kind":"${kind.key}","code":"$ascii"}"""
        val reply=post("create",body,512)
        val key=reply.optString("id")
        require(reply.opt("kind")==kind.key && token.matches(key)) { "短码响应异常，请重试" }
        return key
    }

    fun resolve(text:String, kind:ShortShareKind):String {
        if(!isOnline(text))return text
        val key=id(text)
        val result=post("resolve","""{"id":"$key"}""",AalcImport.MAX_BYTES+256)
        val actual=ShortShareKind.values().firstOrNull { it.key==result.opt("kind") }
        require(actual!=null && result.opt("id")==key) { "短码响应不匹配，请重试" }
        require(actual==kind) { "这是${actual.title}短码，请从${actual.title}入口导入" }
        val ascii=result.opt("code") as? String
        require(ascii!=null && kind.accepts(ascii)) { "短码内容有误，请向分享者核对" }
        return ascii
    }

    fun preview(importer:AalcImport,text:String,weights:Boolean):AalcImportResult {
        val kind=if(weights)ShortShareKind.Theme else ShortShareKind.Team
        val code=resolve(text,kind)
        val hint=if(weights)AalcImportKind.ThemeWeights else AalcImportKind.TeamCode
        val result=importer.read(code.toByteArray(),hint)
        if(isOnline(text)) require(result.kind==(if(weights)AalcImportKind.ThemeWeights else AalcImportKind.Team)) {
            "短码类型与实际内容不符"
        }
        AalcTeamTemplate.validatePreview(result)
        return result
    }
}

private fun postShortCode(path:String,body:String,max:Int):JSONObject {
    val connection=URL("https://bybus.org/api/short/v1/$path").openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects=false
        connection.connectTimeout=8000
        connection.readTimeout=12000
        connection.useCaches=false
        connection.requestMethod="POST"
        connection.doOutput=true
        connection.setRequestProperty("Content-Type","application/json; charset=utf-8")
        connection.setRequestProperty("Accept","application/json")
        val bytes=body.toByteArray()
        connection.setFixedLengthStreamingMode(bytes.size)
        connection.outputStream.use { it.write(bytes) }
        when(connection.responseCode) {
            200 -> Unit
            404 -> throw IllegalArgumentException("找不到短码，请核对后重试")
            413 -> throw IllegalArgumentException("配置过大，请使用离线文件")
            429 -> throw IllegalArgumentException("操作频繁，请稍后再试")
            else -> throw IllegalArgumentException("短码服务暂时不可用，请稍后重试或使用离线码")
        }
        require(connection.contentType?.substringBefore(';')?.trim().equals("application/json",true) &&
            connection.contentLengthLong<=max) { "短码响应异常" }
        val out=ByteArrayOutputStream()
        connection.inputStream.use { stream ->
            val buffer=ByteArray(8192)
            while(true){
                val count=stream.read(buffer)
                if(count<0)break
                require(out.size()+count<=max) { "短码内容过大" }
                out.write(buffer,0,count)
            }
        }
        return JSONObject(out.toString("UTF-8"))
    } catch(e:IOException) {
        throw IllegalArgumentException("无法连接短码服务，请检查网络或使用离线码")
    } catch(e:org.json.JSONException) {
        throw IllegalArgumentException("短码响应异常，请重试")
    } finally {connection.disconnect()}
}
