package com.rabbitc.aicompanion.core.companion

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 自定义性格标签的本地仓库。
 *
 * 用 SharedPreferences 而不是 Room：这是全局界面配置（跟昵称 / 性别一个性质），
 * 不跟着某个角色走，也不进备份；用一个 JSON 字符串整体读写，比加一张表简单得多。
 * 只存标签定义，角色里仍然只存标签名——改定义不会影响已经选好的角色。
 */
object CustomTraitsStore {

    private const val PREFS = "custom_traits"
    private const val KEY_CATALOG = "catalog_v1"
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Stored(val traits: List<CustomTrait> = emptyList())

    /**
     * 进程内缓存。PromptAssembler 是纯 Kotlin（JVM 单测也跑），拿不到 Context，
     * 所以提示词侧读这份缓存；CompanionApp 冷启动和管理页改完后会刷新它。
     * 默认空目录 → 单测里不改变任何既有 prompt 输出。
     */
    @Volatile
    private var cached: CustomTraitCatalog = CustomTraitCatalog()

    /** 提示词侧只读入口：不需要 Context。 */
    fun current(): CustomTraitCatalog = cached

    /** 单测 / 冷启动用：直接装一份目录进缓存。 */
    fun install(catalog: CustomTraitCatalog) {
        cached = catalog
    }

    /**
     * 加载。
     * @param context 上下文
     */
    fun load(context: Context): CustomTraitCatalog = runCatching {
        val raw = prefs(context).getString(KEY_CATALOG, null) ?: return@runCatching CustomTraitCatalog()
        val stored = json.decodeFromString<Stored>(raw)
        // 防御性去重：老版本 / 手改 prefs 可能带来重名，读取时丢掉后面的重复项。
        val seen = HashSet<String>()
        CustomTraitCatalog(stored.traits.filter { seen.add(it.label) })
    }.getOrDefault(CustomTraitCatalog()).also { cached = it }

    /**
     * 保存。
     * @param context 上下文
     * @param catalog 选项目录
     */
    fun save(context: Context, catalog: CustomTraitCatalog) {
        prefs(context).edit()
            .putString(KEY_CATALOG, json.encodeToString(Stored.serializer(), Stored(catalog.traits)))
            .apply()
        cached = catalog
    }

    /** 新增一条；调用方先做 [CustomTraits.validateLabel] 校验。 */
    fun add(context: Context, trait: CustomTrait): CustomTraitCatalog {
        val next = CustomTraitCatalog(load(context).traits + trait)
        save(context, next)
        return next
    }

    /** 按 id 改一条；id 不存在则原样返回。 */
    fun update(context: Context, trait: CustomTrait): CustomTraitCatalog {
        val next = CustomTraitCatalog(load(context).traits.map { if (it.id == trait.id) trait else it })
        save(context, next)
        return next
    }

    /** 按 id 删一条。角色档案里存的是标签名，删定义后旧角色仍带着这个名字，不会报错。 */
    fun delete(context: Context, id: String): CustomTraitCatalog {
        val next = CustomTraitCatalog(load(context).traits.filterNot { it.id == id })
        save(context, next)
        return next
    }

    /**
     * 读取偏好设置。
     * @param context 上下文
     */
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
