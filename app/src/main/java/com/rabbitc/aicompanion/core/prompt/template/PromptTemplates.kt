package com.rabbitc.aicompanion.core.prompt.template

/**
 * 提示词模板的加载入口。
 *
 * 模板放在 `src/main/resources/prompts/` 目录下的 `.tmpl` 文件里：构建时随 APK 打进包，
 * 运行时从 classpath 读，不依赖外部文件（和 HareParse 把 templates 编进可执行文件的思路一致）。
 * 单元测试也用同一套 classpath，不需要 Android Context。
 */
object PromptTemplates {

    private val engine = TemplateEngine { name -> load(name) }
    private val cache = HashMap<String, String>()

    /** 按模板名渲染；[model] 见 [TemplateEngine.render]。 */
    fun render(name: String, model: Map<String, Any?>): String = engine.render(name, model)

    /** 取一段模板原文（给不想走渲染的兼容入口用）。 */
    fun snippet(name: String): String = load(name)

    /**
     * 加载。
     * @param name 名称
     */
    private fun load(name: String): String = cache.getOrPut(name) {
        val path = "prompts/$name.tmpl"
        val stream = PromptTemplates::class.java.classLoader?.getResourceAsStream(path)
            ?: error("缺少提示词模板：$path")
        stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }
}
