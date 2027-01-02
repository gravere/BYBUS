package com.example.limbuszhcn

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.io.ByteArrayOutputStream

internal class PortalError(val status:Int,message:String,val retrySeconds:Int=0) : Exception(message)
internal class PortalResponse(val result:JSONObject, val session:String?=null)
internal fun interface PortalTransport {
    fun request(path:String,body:JSONObject?,session:String?):PortalResponse
}

/** Never share the game's WebView jar or follow a redirect carrying a diagnostic or a password. */
internal object PortalHttp : PortalTransport {
    const val SITE="https://www.bybus.org"
    private val cookie=Regex("""^bybus_sid=([a-fA-F0-9]{64})(?:;|$)""")
    fun sessionCookie(headers:Map<String?,List<String>>):String? =
        headers.filterKeys{it.equals("Set-Cookie",true)}.values.flatten()
            .mapNotNull{cookie.find(it.trim())?.groupValues?.get(1)}.singleOrNull()

    override fun request(path:String,body:JSONObject?,session:String?):PortalResponse {
        require((session!=null && CommunityPaths.accepts(path)) || path.matches(Regex("""(?:auth/(?:register|login|me|send-code|logout)|feedback(?:/mine(?:\?before=[0-9]+)?|/[0-9]+/withdraw)?)""")))
        val conn=URL("$SITE/api/$path").openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects=false
            conn.useCaches=false
            conn.connectTimeout=12000
            conn.readTimeout=if(path=="feedback" || path=="auth/send-code")45000 else 20000
            conn.setRequestProperty("Accept","application/json")
            conn.setRequestProperty("Cache-Control","no-store")
            conn.setRequestProperty("User-Agent","BYBUS-Android/1.5")
            session?.let{
                require(it.matches(Regex("[a-fA-F0-9]{64}")))
                conn.setRequestProperty("Cookie","bybus_sid=$it")
            }
            if(body!=null) {
                val bytes=body.toString().toByteArray()
                require(bytes.size<=3_200_000)
                conn.requestMethod="POST"
                conn.doOutput=true
                conn.setRequestProperty("Content-Type","application/json; charset=utf-8")
                conn.setFixedLengthStreamingMode(bytes.size)
                try {conn.outputStream.use{it.write(bytes)}} finally {bytes.fill(0)}
            }
            val status=conn.responseCode
            val stream=if(status in 200..299)conn.inputStream else conn.errorStream
            val result=stream?.use { input->
                val data=ByteArrayOutputStream()
                val block=ByteArray(8192)
                while(true) {
                    val count=input.read(block)
                    if(count<0)break
                    if(data.size()+count>1_500_000)throw PortalError(status,"网站返回的数据过大")
                    data.write(block,0,count)
                }
                runCatching{JSONObject(data.toString("UTF-8"))}.getOrNull()
            }
            if(status !in 200..299 || result?.opt("ok")!=true) {
                val reason=result?.optString("message")?.trim()?.takeIf{it.isNotBlank()&&it.length<=200}
                throw PortalError(status,reason?:when(status) {
                    401->"请重新登录 BYBUS"
                    413->"诊断包过大，请重新生成"
                    429->"操作过于频繁，请稍后再试"
                    else->"暂时无法连接 BYBUS 官网，请稍后重试"
                },result?.optInt("retryAfterSeconds")?.coerceIn(0,3600)?:0)
            }
            return PortalResponse(result,sessionCookie(conn.headerFields))
        } finally {conn.disconnect()}
    }
}

internal data class PortalUser(val id:String,val name:String,val code:String,val role:String="trainee",val level:Int=1) {
    val admin get()=role=="conductor"
    val badge get()=communityRank(role,level)
}
internal class PortalLogin(val user:PortalUser,val session:String)
internal data class FeedbackRecord(val id:Long,val kind:String,val category:String,val device:String,val version:String,
    val message:String,val status:String,val reply:String,val size:Int,val created:String,val remainingMs:Long)
internal data class PortalHistory(val items:List<FeedbackRecord>,val next:Long?)
internal val portalCategories=linkedMapOf("startup" to "启动", "cruise" to "巡航","battle" to "战斗",
    "shop" to "商店","translation" to "汉化","mod" to "Mod","resource" to "资源","other" to "其他")
internal val portalLabels=mapOf("new" to "已提交","triage" to "排查中","need_info" to "待补充","fixed" to "已修复",
    "verified" to "复验通过","closed" to "已关闭","withdrawn" to "已撤回")

internal class PortalApi(private val http:PortalTransport=PortalHttp) {
    private fun account(r:JSONObject):PortalUser {
        val u=r.optJSONObject("user")?:throw PortalError(401,"登录已过期，请重新登录")
        val id=u.optString("id")
        if(id.isBlank())throw PortalError(401,"没有读取到登录账号，请重试")
        return PortalUser(id,u.getString("username"),u.clean("userCode",32),u.clean("role",32),u.optInt("level",1).coerceAtLeast(1))
    }
    fun me(session:String)=account(http.request("auth/me",null,session).result)
    fun code(email:String):Pair<Int,String> {
        val result=http.request("auth/send-code",JSONObject().put("email",email.trim()),null).result
        return result.optInt("cooldownSeconds",60).coerceIn(1,3600) to
            result.clean("message",180).ifEmpty{"验证码已发送，请查收邮件。"}
    }
    fun authenticate(identifier:String,password:String,registrationName:String?=null,code:String=""):PortalLogin {
        val body=JSONObject().put("password",password)
        if(registrationName!=null)body.put("username",registrationName.trim()).put("email",identifier.trim()).put("emailCode",code.trim())
        else body.put("identifier",identifier.trim())
        val res=http.request(if(registrationName!=null)"auth/register" else "auth/login",body,null)
        return PortalLogin(account(res.result),res.session?:throw PortalError(0,"登录凭证未收到，请重新登录"))
    }
    fun logout(token:String) {http.request("auth/logout",JSONObject(),token)}
    fun history(session:String,before:Long?=null):PortalHistory {
        val reply=http.request("feedback/mine"+(before?.takeIf{it>0}?.let{"?before=$it"}?:""),null,session).result
        val a=reply.getJSONArray("items")
        val serverTime=reply.optLong("serverTime")
        val items=(0 until minOf(a.length(),50)).map { i->
            val r=a.getJSONObject(i)
            val created=r.optString("created_at")
            val age=runCatching {serverTime-java.time.Instant.parse(created).toEpochMilli()}.getOrNull()
            val left=if(r.optInt("can_withdraw")==1 && age!=null && age in 0 until 86400000L)86400000L-age else 0L
            FeedbackRecord(r.getLong("id"),r.optString("kind"),r.optString("category"),r.optString("device"),
                r.optString("version"),r.optString("body"),r.optString("status"),r.optString("maintainer_note"),
                r.optInt("attachment_size"),created,left)
        }
        return PortalHistory(items,reply.optLong("next").takeIf{it>0 && (before==null||it<before)})
    }
    fun send(session:String,owner:String,category:String,device:String,version:String,message:String,archive:ByteArray?):Long {
        require(owner.isNotBlank()&&category in portalCategories&&device.trim().length in 1..80&&version.trim().length in 1..40)
        require(message.trim().length in 6..3000)
        val body=JSONObject().put("source","android").put("owner",owner)
            .put("kind",if(archive==null)"suggestion" else "bug").put("category",category)
            .put("device",device.trim()).put("version",version).put("body",message.trim())
        if(archive!=null) {
            require(archive.size in 1..2*1024*1024)
            body.put("attachmentName","BYBUS-Android.zip").put("attachmentMime","application/zip")
                .put("attachmentBase64",Base64.getEncoder().encodeToString(archive))
        }
        return http.request("feedback",body,session).result.getLong("id").also{require(it>0)}
    }
    fun withdraw(token:String,id:Long) {
        require(id>0)
        val result=http.request("feedback/$id/withdraw",JSONObject(),token).result
        require(result.getLong("id")==id && result.optString("status")=="withdrawn")
    }
}
