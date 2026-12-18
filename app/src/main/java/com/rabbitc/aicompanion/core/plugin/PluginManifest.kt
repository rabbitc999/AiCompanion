package com.rabbitc.aicompanion.core.plugin

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 插件清单（`manifest.json`）。
 *
 * 只声明"插件能做什么"，不含实现。`kind` 决定 SKILL.md 的注入方式：
 * prompt 类由 `on_prompt` 运行时决定，tool 类随工具注册注入。
 */
@Serializable
data class PluginManifest(
    val id: String,
    val name: String,
    /** 展示用作者名；内置插件统一署名小兔糖糖_OvO。 */
    val author: String = "小兔糖糖_OvO",
    /** 命名空间：同名包可用 authorId.pluginId 访问。 */
    val authorId: String = "rabbitc",
    val version: String = "1.0.0",
    @SerialName("minAppVersion") val minAppVersion: String = "",
    @SerialName("apiVersion") val apiVersion: Int = 1,
    /**
     * 宿主 API 兼容区间。缺省 0 表示不限（兼容老插件）；填写后加载时校验当前宿主 API 版本
     * （[HOST_API_VERSION]）落在 [apiVersionMin, apiVersionMax] 内，否则拒绝加载并记审计。
     */
    @SerialName("apiVersionMin") val apiVersionMin: Int = 0,
    @SerialName("apiVersionMax") val apiVersionMax: Int = 0,
    /** 依赖的插件（id + 版本下限）。加载时要求依赖已扫描到且版本满足，否则拒绝加载。 */
    @SerialName("dependsOn") val dependsOn: List<PluginDependency> = emptyList(),
    val kind: List<String> = listOf("tool"),
    val hooks: List<String> = emptyList(),
    val commands: List<String> = emptyList(),
    val tools: List<String> = emptyList(),
    val timers: List<PluginTimer> = emptyList(),
    /** 声明式 UI 扩展点：chat_toolbar / settings_page / detail_page。 */
    val ui: List<PluginUiExtension> = emptyList(),
    /** 允许 require 的其他插件模块；设置与密钥不会随模块共享。 */
    val moduleDependencies: List<PluginModuleDependency> = emptyList(),
    val permissions: List<String> = emptyList(),
    val settings: List<PluginSettingDef> = emptyList(),
    val skill: String = "",
    /**
     * 声明式提示词增强：插件无需写 Lua `on_prompt`，在这里写一段文本即可注入动态上下文。
     *
     * 用途：用户插件可据此声明《你有能力真正完成下面的事》这类能力提示，
     * 不必为了拼一段静态文本额外建 LuaState。与 `on_prompt` 返回的 fragment 合并，
     * 声明式在前、Lua 在后；两者都为空时本插件不注入任何提示词。
     */
    @SerialName("promptText") val promptText: String = "",
    /** 可选介绍页：插件详情 Activity 会渲染这个 Markdown 文件。 */
    val readme: String = "README.md",
    val entry: String = "main.lua",
) {
    val isPrompt: Boolean get() = "prompt" in kind
    val isTool: Boolean get() = "tool" in kind
    fun hasHook(name: String): Boolean = name in hooks

    /** API 兼容区间是否覆盖当前宿主版本；min/max 为 0 表示该侧不限。 */
    fun apiCompatible(hostVersion: Int = HOST_API_VERSION): Boolean =
        (apiVersionMin <= 0 || hostVersion >= apiVersionMin) &&
            (apiVersionMax <= 0 || hostVersion <= apiVersionMax)

    companion object {
        /** 当前宿主实现的插件 API 版本。manifest 的 apiVersionMin/Max 与之比对。 */
        const val HOST_API_VERSION = 1

        /** 宽松解析：插件作者多写字段、少写可选字段都不该让整个插件加载失败。 */
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        fun parse(text: String): PluginManifest = json.decodeFromString(serializer(), text)
    }
}

/** 插件依赖声明：按 id 依赖另一插件，[minVersion] 为最低版本（含），空表示不限制版本。 */
@Serializable
data class PluginDependency(
    val id: String,
    @SerialName("minVersion") val minVersion: String = "",
)

/**
 * 语义化版本比较（只比数字段，忽略 `v` 前缀与预发布后缀），纯函数便于单测。
 * 例如 1.10.0 > 1.9.0；无法解析时返回 false（保守：不认为满足，避免误放行）。
 */
fun versionAtLeast(actual: String, required: String): Boolean {
    if (required.isBlank()) return true
    fun parse(v: String): List<Int>? {
        val core = v.trim().lowercase().removePrefix("v").split('-', '+').first()
        if (core.isEmpty()) return null
        val parts = core.split('.')
        return parts.map { it.toIntOrNull() ?: return null }
    }
    val a = parse(actual) ?: return false
    val b = parse(required) ?: return false
    for (i in 0 until maxOf(a.size, b.size)) {
        val ai = a.getOrElse(i) { 0 }
        val bi = b.getOrElse(i) { 0 }
        if (ai > bi) return true
        if (ai < bi) return false
    }
    return true
}

@Serializable
data class PluginTimer(
    val id: String,
    @SerialName("interval_minutes") val intervalMinutes: Int = 15,
)

/** UI 扩展点声明：只声明位置，具体节点由 `render_ui(ctx)` 返回受限 JSON。 */
@Serializable
data class PluginUiExtension(
    val point: String,
    val label: String = "",
)

/**
 * 跨插件 Lua 模块依赖。只开放 `modules` 列出的包内路径；
 * 被加载的模块运行在调用方 LuaState 中，读到的是调用方的 host_* 能力，不共享设置与密钥。
 */
@Serializable
data class PluginModuleDependency(
    val plugin: String,
    val modules: List<String> = emptyList(),
)

/**
 * 设置项声明。`section` / `group` 只是标题节点，不含 `key`。
 * 扁平数组（无 section/group）等价于一个无标题分组。
 */
@Serializable
data class PluginSettingDef(
    val key: String = "",
    val type: String = "string",
    val label: String = "",
    val default: String = "",
    val section: String = "",
    val group: String = "",
    val items: List<PluginSettingDef> = emptyList(),
    val options: List<String> = emptyList(),
    /** choice 类型是否多选；多选时值用英文逗号连接。 */
    val multiple: Boolean = false,
) {
    val isSection: Boolean get() = section.isNotBlank() && key.isBlank() && items.isNotEmpty()
    val isGroup: Boolean get() = group.isNotBlank() && key.isBlank() && items.isNotEmpty()
    val isSecret: Boolean get() = type == "secret"
}

/**
 * 设置值类型校验，纯 JVM 可测。
 *
 * 日期时间用 java.time 解析，避免把格式错误带进插件；image 只接受本地路径，
 * content:// 绝不持久化（相册选择后先复制进 filesDir 再存路径）。
 */
fun pluginSettingValueValid(def: PluginSettingDef, value: String): Boolean = when (def.type) {
    "int" -> value.toIntOrNull() != null
    "number" -> value.toDoubleOrNull() != null
    "bool" -> value == "true" || value == "false"
    "date" -> runCatching { java.time.LocalDate.parse(value) }.isSuccess
    "dateTime" -> runCatching { java.time.LocalDateTime.parse(value.replace(' ', 'T')) }.isSuccess
    "time" -> runCatching { java.time.LocalTime.parse(value) }.isSuccess
    "choice", "enum" -> {
        // options 支持 "显示文本|存储值"：校验按竖线右边的真实值比对。
        val allowed = def.options.map { it.substringAfter('|', it) }
        value.split(',').all { it.isBlank() || allowed.isEmpty() || it in allowed }
    }
    "secret" -> true
    "image" -> value.isBlank() || (!value.startsWith("content://") && !value.startsWith("file://"))
    else -> true
}
