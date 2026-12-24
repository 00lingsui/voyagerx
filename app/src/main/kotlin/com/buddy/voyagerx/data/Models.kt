package com.buddy.voyagerx.data

/** 一条消息。role: "user" | "model" */
data class Msg(
    var role: String = "model",
    var text: String = "",
    var time: Long = System.currentTimeMillis()
) {
    val isUser: Boolean
        get() = role == "user"
}

/** 一次对话快照 */
data class Conv(
    var id: String = "",
    var title: String = "",
    var createdAt: Long = 0L,
    var updatedAt: Long = 0L,
    var starred: Boolean = false,
    var folder: String = "",
    var messages: MutableList<Msg> = mutableListOf()
) {
    val size: Int
        get() = messages.size

    fun preview(): String {
        val first = messages.firstOrNull()?.text ?: return ""
        return if (first.length > 60) "${first.take(60)}…" else first
    }
}

/** 提示词条目 */
data class Prompt(
    var id: String = "",
    var title: String = "",
    var content: String = ""
)
