package com.example.limbuszhcn

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

internal data class DesktopImage(val id: String, val number: Int, val addedAt: Long, val file: File) {
    val label get() = "图片 $number"
    fun bitmap(): Bitmap? = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
}

/** The selected image and its history survive picker/activity recreation and application updates. */
internal class DesktopImageStore(private val directory: File) {
    private val index get() = AtomicFile(File(directory, "images.json"))
    private val idPattern = Regex("[0-9a-f]{64}")

    private fun load(): JSONObject {
        directory.mkdirs()
        if (index.baseFile.exists() || File(directory, "images.json.bak").exists()) {
            return index.openRead().use { input ->
                require(input.channel.size() <= 256 * 1024) { "图标记录无法读取" }
                JSONObject(input.bufferedReader().readText())
            }
        }
        val state = JSONObject().put("images", JSONArray()).put("nextNumber", 1)
        // The old version retained only the latest selected image and the last requested one.
        for (name in listOf("custom.png", "pinned.png")) {
            val file = File(directory, name)
            if (file.isFile && file.length() in 1..2 * 1024 * 1024) {
                val bytes = AtomicFile(file).openRead().use { it.readBytes() }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth in 1..512 && bounds.outHeight in 1..512) {
                    val id = add(state, bytes, file.lastModified())
                    if (name == "custom.png") state.put("selected", id)
                }
            }
        }
        save(state)
        return state
    }

    private fun entries(state: JSONObject): List<DesktopImage> {
        val list = state.getJSONArray("images")
        return (0 until list.length()).mapNotNull { i ->
            val item = list.getJSONObject(i)
            val id = item.getString("id")
            if (!idPattern.matches(id)) null else {
                val file = File(directory, "$id.png")
                if (!file.isFile || file.length() !in 1..2 * 1024 * 1024) null
                else DesktopImage(id, item.getInt("number"), item.getLong("addedAt"), file)
            }
        }
    }

    fun history(): List<DesktopImage> = synchronized(LOCK) { entries(load()).sortedByDescending { it.addedAt } }
    fun current(): DesktopImage? = synchronized(LOCK) {
        val state = load()
        entries(state).firstOrNull { it.id == state.optString("selected") }
    }
    fun find(id: String): DesktopImage? = history().firstOrNull { it.id == id }

    fun import(png: ByteArray): DesktopImage = synchronized(LOCK) {
        val state = load()
        val id = add(state, png, System.currentTimeMillis())
        state.put("selected", id)
        save(state)
        entries(state).first { it.id == id }
    }

    fun select(id: String) = synchronized(LOCK) {
        val state = load()
        require(entries(state).any { it.id == id }) { "这张图片已不存在，请重新选择" }
        state.put("selected", id)
        save(state)
    }

    fun clear() = synchronized(LOCK) {
        val state = load()
        state.remove("selected")
        save(state)
    }

    fun delete(id: String) = synchronized(LOCK) {
        require(idPattern.matches(id))
        val state = load()
        val all = state.getJSONArray("images")
        val retained = JSONArray()
        for (i in 0 until all.length()) {
            val entry = all.getJSONObject(i)
            if (entry.getString("id") != id) retained.put(entry)
        }
        state.put("images", retained)
        if (state.optString("selected") == id) state.remove("selected")
        save(state)
        AtomicFile(File(directory, "$id.png")).delete()
        // Legacy copies must not retain deleted personal images or re-import them later.
        for (name in listOf("custom.png", "pinned.png")) {
            val legacy = File(directory, name)
            if (legacy.isFile && legacy.length() <= 2 * 1024 * 1024 && hash(legacy.readBytes()) == id)
                AtomicFile(legacy).delete()
        }
    }

    private fun add(state: JSONObject, png: ByteArray, time: Long): String {
        require(png.size in 1..2 * 1024 * 1024)
        val id = hash(png)
        val list = state.getJSONArray("images")
        if ((0 until list.length()).none { list.getJSONObject(it).getString("id") == id }) {
            val number = state.getInt("nextNumber")
            list.put(JSONObject().put("id", id).put("number", number).put("addedAt", time))
            state.put("nextNumber", number + 1)
        }
        write(File(directory, "$id.png"), png)
        return id
    }

    private fun save(state: JSONObject) = write(index.baseFile, state.toString().toByteArray(Charsets.UTF_8))
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        private val LOCK = Any()
        fun write(file: File, bytes: ByteArray) {
            val atomic = AtomicFile(file)
            val stream = atomic.startWrite()
            try { stream.write(bytes); atomic.finishWrite(stream) }
            catch (error: Throwable) { atomic.failWrite(stream); throw error }
        }
    }
}
