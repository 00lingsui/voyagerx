package com.buddy.voyagerx.core

import android.util.Log
import com.buddy.voyagerx.data.Conv
import com.buddy.voyagerx.data.Msg
import com.buddy.voyagerx.data.Prompt
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.math.abs

/**
 * 本地数据仓库：单文件 JSON（voyager_store.json）。
 * 没有引入 Room / SQLite，目的是让备份与迁移只用一个文件。
 */
class Store {

    val conversations: MutableList<Conv> = mutableListOf()
    val prompts: MutableList<Prompt> = mutableListOf()
    val folders: MutableList<String> = mutableListOf()

    var autoSnapshot: Boolean = true
    var bubbleVisible: Boolean = true

    @Synchronized
    fun save(file: File): Boolean = runCatching {
        write(file, toJson().toString())
        true
    }.onFailure { t ->
        Log.e(TAG, "save store failed", t)
    }.getOrDefault(false)

    fun toJson(): JSONObject = JSONObject().apply {
        runCatching {
            put("version", 1)
            put("autoSnapshot", autoSnapshot)
            put("bubbleVisible", bubbleVisible)

            put("folders", JSONArray().apply {
                folders.forEach { put(it) }
            })

            put("prompts", JSONArray().apply {
                prompts.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id)
                        put("title", p.title)
                        put("content", p.content)
                    })
                }
            })

            put("conversations", JSONArray().apply {
                conversations.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("title", c.title)
                        put("createdAt", c.createdAt)
                        put("updatedAt", c.updatedAt)
                        put("starred", c.starred)
                        put("folder", c.folder)
                        put("messages", JSONArray().apply {
                            c.messages.forEach { m ->
                                put(JSONObject().apply {
                                    put("role", m.role)
                                    put("text", m.text)
                                    put("time", m.time)
                                })
                            }
                        })
                    })
                }
            })
        }
    }

    /** 写入（或合并）一个快照；返回最终落库的 Conv */
    @Synchronized
    fun put(incoming: Conv): Conv {
        if (incoming.id.isEmpty()) {
            incoming.id = UUID.randomUUID().toString()
        }
        val now = System.currentTimeMillis()
        if (incoming.createdAt == 0L) {
            incoming.createdAt = now
        }
        incoming.updatedAt = now
        if (incoming.messages.size > MAX_MSG) {
            incoming.messages = incoming.messages.take(MAX_MSG).toMutableList()
        }

        // 同尾消息的快照视为同一轮对话，就地更新而不是新增
        val tail = incoming.messages.lastOrNull()?.text.orEmpty()
        val head = incoming.messages.firstOrNull()?.text
        val iterator = conversations.iterator()
        while (iterator.hasNext()) {
            val old = iterator.next()
            val oldTail = old.messages.lastOrNull()?.text.orEmpty()
            val sameTail = tail.isNotEmpty() && tail == oldTail
            val sameHead = head != null && old.messages.firstOrNull()?.text == head
            val recent = abs(incoming.updatedAt - old.updatedAt) < MERGE_WINDOW_MS
            if ((sameTail && recent) || (sameHead && sameTail)) {
                iterator.remove()
                incoming.id = old.id
                incoming.createdAt = old.createdAt
                incoming.starred = old.starred
                if (old.folder.isNotEmpty()) {
                    incoming.folder = old.folder
                }
                break
            }
        }

        conversations.add(0, incoming)
        while (conversations.size > MAX_CONV) {
            conversations.removeAt(conversations.lastIndex)
        }
        return incoming
    }

    @Synchronized
    fun findById(id: String?): Conv? =
        if (id == null) null else conversations.firstOrNull { it.id == id }

    @Synchronized
    fun remove(id: String) {
        conversations.removeAll { it.id == id }
    }

    @Synchronized
    fun addFolder(name: String?) {
        val trimmed = name?.trim().orEmpty()
        if (trimmed.isNotEmpty() && trimmed !in folders) {
            folders.add(trimmed)
        }
    }

    @Synchronized
    fun removeFolder(name: String) {
        if (name == "默认") return
        folders.remove(name)
        conversations.forEach { if (it.folder == name) it.folder = "" }
    }

    companion object {
        private const val TAG = "VoyagerX/Store"
        private const val MERGE_WINDOW_MS = 30 * 60 * 1000L

        /** 最多保留的对话快照数 */
        const val MAX_CONV = 300

        /** 单个快照最多保留的消息数 */
        const val MAX_MSG = 600

        fun load(file: File?): Store {
            val store = Store()
            if (file != null && file.exists()) {
                runCatching {
                    val o = JSONObject(read(file))
                    store.autoSnapshot = o.optBoolean("autoSnapshot", true)
                    store.bubbleVisible = o.optBoolean("bubbleVisible", true)

                    o.optJSONArray("folders")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            store.folders.add(arr.optString(i, ""))
                        }
                    }

                    o.optJSONArray("prompts")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val p = arr.optJSONObject(i) ?: continue
                            store.prompts.add(
                                Prompt(
                                    id = p.optString("id", UUID.randomUUID().toString()),
                                    title = p.optString("title", ""),
                                    content = p.optString("content", "")
                                )
                            )
                        }
                    }

                    o.optJSONArray("conversations")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            convFromJson(arr.optJSONObject(i))?.let { store.conversations.add(it) }
                        }
                    }
                }.onFailure { t ->
                    Log.e(TAG, "load store failed, start empty", t)
                }
            }
            if (store.folders.isEmpty()) {
                store.folders.add("默认")
            }
            return store
        }

        private fun convFromJson(o: JSONObject?): Conv? {
            if (o == null) return null
            val createdAt = o.optLong("createdAt", 0L)
            val msgs = mutableListOf<Msg>()
            o.optJSONArray("messages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    msgs.add(
                        Msg(
                            role = m.optString("role", "model"),
                            text = m.optString("text", ""),
                            time = m.optLong("time", 0L)
                        )
                    )
                }
            }
            return Conv(
                id = o.optString("id", UUID.randomUUID().toString()),
                title = o.optString("title", ""),
                createdAt = createdAt,
                updatedAt = o.optLong("updatedAt", createdAt),
                starred = o.optBoolean("starred", false),
                folder = o.optString("folder", ""),
                messages = msgs
            )
        }

        @Throws(IOException::class)
        fun read(file: File): String = file.readText(StandardCharsets.UTF_8)

        /** 先写临时文件再原子替换，避免进程被杀时写坏主文件 */
        @Throws(IOException::class)
        fun write(file: File, content: String) {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val bytes = content.toByteArray(StandardCharsets.UTF_8)
            val tmp = File(parent, "${file.name}.tmp")
            FileOutputStream(tmp, false).use { os ->
                os.write(bytes)
                os.flush()
                os.fd.sync()
            }
            if (!tmp.renameTo(file)) {
                // 部分 FUSE / SDCardFS 挂载不允许直接覆盖已存在文件，退回直接写入
                FileOutputStream(file, false).use { os ->
                    os.write(bytes)
                    os.flush()
                    os.fd.sync()
                }
                tmp.delete()
            }
        }
    }
}
