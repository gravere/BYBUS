package com.example.limbuszhcn.automation

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** This index describes identities, never account ownership, levels or the equipped team. */
internal object CruiseIdentityIndex {
    private const val SOURCE = "https://limbus-assets.eldritchtools.com/data/identities.json"
    private const val KEY = "identity-catalog.v1"
    private val lock = Any()
    private fun valid(id:Int) = CruiseSinners.index(id) != null && id % 100 in 1..99
    fun compact(source:JSONObject):JSONObject {
        require(source.length() in 12..1188)
        val result = JSONObject()
        for (key in source.keys()) {
            val id = key.toInt()
            val row = source.getJSONObject(key)
            require(valid(id) && id.toString() == key && row.get("sinnerId") == id / 100 - 100)
            val name = row.getString("name").trim()
            require(name.length in 1..160 && name.none { it.isISOControl() })
            result.put(key, name)
        }
        require((101..112).all { result.has((it * 100 + 1).toString()) })
        return result
    }

    fun enrich(book:SmartSkillBook.Book, source:JSONObject?):SmartSkillBook.Book {
        if (source == null || source.length() !in 1..1188) return book
        val names = book.titles.toMutableMap()
        for (key in source.keys()) {
            val id=key.toIntOrNull() ?: continue
            val title=source.opt(key) as? String ?: continue
            if (valid(id) && title.length in 1..160) names.putIfAbsent(id,title)
        }
        return book.copy(titles=names)
    }

    fun read(context:Context, refresh:Boolean):SmartSkillBook.Book = synchronized(lock) {
        val book=SmartSkillBook.load(context.filesDir.toPath().resolve("translation-cache"),force=refresh)
        val old=CruiseCatalogSync.cached(context,KEY)
        if (!refresh) return@synchronized enrich(book,old)
        val index=compact(CruiseCatalogSync.read(SOURCE))
        // Refuse partial updates. A temporarily old CDN copy must not drop a new identity.
        require(old==null || old.keys().asSequence().all(index::has))
        CruiseCatalogSync.save(context,KEY,index)
        enrich(book,index)
    }
}

@Composable internal fun RefreshIdentityIndex(book:SmartSkillBook.Book, update:(SmartSkillBook.Book)->Unit) {
    val ctx=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("人格库 · " + book.titles.size,style=MaterialTheme.typography.titleSmall)
            Text(message.ifEmpty { "更新名称与编号，不改持有和编队" },style=MaterialTheme.typography.bodySmall,color=C.Muted)
        }
        CruiseAction(if(running)"同步中" else "同步人格",CruiseIcon.Sync,enabled=!running,busy=running) {
            if(!running) {
                running=true
                scope.launch {
                    try {
                        val next=withContext(Dispatchers.IO) { CruiseIdentityIndex.read(ctx,true) }
                        val added=(next.titles.keys - book.titles.keys).size
                        update(next)
                        message=if (added==0) "已更新至最新资料" else "新增 $added 个人格"
                    } catch (cancel:kotlinx.coroutines.CancellationException) { throw cancel }
                    catch (_:Exception) { message="同步失败，保留原资料。请重试" }
                    finally { running=false }
                }
            }
        }
    }
}
