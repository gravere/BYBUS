package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.io.File
import java.util.zip.*

class PortalApiTest {
    @Test fun onlySessionCookieAndNeverOtherCookiesOrAWholeHeader() {
        val key="b".repeat(64)
        assertEquals(key,PortalHttp.sessionCookie(mapOf("set-cookie" to listOf("other=a","bybus_sid=$key; Path=/; Secure; HttpOnly"))))
        assertNull(PortalHttp.sessionCookie(mapOf("Set-Cookie" to listOf("other=bybus_sid=$key"))))
        assertNull(PortalHttp.sessionCookie(mapOf("Set-Cookie" to listOf("bybus_sid=foo;Path=/"))))
        assertNull(PortalHttp.sessionCookie(mapOf("Set-Cookie" to listOf("bybus_sid=$key","bybus_sid=$key"))))
        val filtered="Cookie: bybus_sid=$key; emailCode=555555; next".redactedAndBounded(1024)
        assertFalse(filtered.contains(key));assertFalse(filtered.contains("555555"))
        assertThrows(IllegalArgumentException::class.java){PortalHttp.request("auth/login?redirect=other",null,null)}
    }

    @Test fun withdrawWindowUsesServerTimeAndHistoryHasNoUploadBody() {
        val creation="2026-01-01T00:00:00Z"
        val start=java.time.Instant.parse(creation).toEpochMilli()
        var now=start+86_399_999L
        var sent:JSONObject?=null
        val api=PortalApi {path,body,token->
            assertEquals("session",token)
            if(path=="feedback"){sent=body;PortalResponse(JSONObject().put("id",23))}
            else {
                assertEquals("feedback/mine?before=24",path)
                val obj=JSONObject().put("id",23).put("created_at",creation).put("can_withdraw",1)
                PortalResponse(JSONObject().put("serverTime",now).put("items",org.json.JSONArray().put(obj)))
            }
        }
        assertEquals(23L,api.send("session","u", "cruise","device","1.5","测试用的功能建议",null))
        assertEquals("u",sent?.getString("owner"))
        assertFalse(sent!!.has("attachmentBase64"))
        assertEquals(1L,api.history("session",24).items.single().remainingMs)
        now++
        assertEquals(0L,api.history("session",24).items.single().remainingMs)
        assertThrows(IllegalArgumentException::class.java) {
            api.send("session","u","other","device","1.5","测试用的问题描述",ByteArray(2*1024*1024+1))
        }
    }

    @Test fun constrainedDiagnosticKeepsJsonAndRecentLogAndLeavesOriginalIntact() {
        val f=File.createTempFile("diagnostic-", ".zip")
        try {
            ZipOutputStream(f.outputStream()).use { out->
                out.putNextEntry(ZipEntry("cruise-state.json"));out.write("""{"schema":2}""".toByteArray())
                out.closeEntry()
                out.putNextEntry(ZipEntry("persistent/main.log"))
                out.write(ByteArray(3*1024*1024).also{java.util.Random(8L).nextBytes(it)})
                out.write("end marker".toByteArray())
            }
            val raw=f.length()
            val data=PortalDiagnostics.fit(f)
            assertEquals(raw,f.length())
            assertTrue(raw>PortalDiagnostics.LIMIT && data.size<=PortalDiagnostics.LIMIT)
            ZipInputStream(data.inputStream()).use { zip->
                assertEquals("cruise-state.json",zip.nextEntry.name)
                assertEquals(2,JSONObject(String(zip.readBytes())).getInt("schema"))
                assertEquals("persistent/main.log",zip.nextEntry.name)
                assertTrue(String(zip.readBytes()).endsWith("end marker"))
                assertEquals("upload-limits.txt",zip.nextEntry.name)
            }
        } finally {f.delete()}
    }
}
