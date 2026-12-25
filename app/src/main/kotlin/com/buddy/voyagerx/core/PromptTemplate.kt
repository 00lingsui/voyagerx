package com.buddy.voyagerx.core

/**
 * 提示词变量占位符工具：支持 `{主题}`、`{语言}` 等占位符提取与替换。
 */
object PromptTemplate {

    private val PLACEHOLDER_REGEX = Regex("\\{([^{}\\r\\n]{1,32})\\}")

    /** 按出现顺序返回去重后的占位符名称列表 */
    fun extractVariables(template: String): List<String> {
        val out = LinkedHashSet<String>()
        for (m in PLACEHOLDER_REGEX.findAll(template)) {
            val name = m.groupValues[1].trim()
            if (name.isNotEmpty()) out.add(name)
        }
        return out.toList()
    }

    /** 将占位符替换为用户填写的值（未填的保留原占位符） */
    fun render(template: String, values: Map<String, String>): String =
        PLACEHOLDER_REGEX.replace(template) { m ->
            val key = m.groupValues[1].trim()
            val v = values[key]
            if (v.isNullOrEmpty()) m.value else v
        }
}
