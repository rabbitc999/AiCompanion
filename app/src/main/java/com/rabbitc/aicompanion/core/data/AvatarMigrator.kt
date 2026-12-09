package com.rabbitc.aicompanion.core.data

import androidx.sqlite.db.SupportSQLiteDatabase
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.ui.avatar.Gender
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/**
 * 头像迁移：把老版本指向矢量头像的 `avatarUri` 按性别随机映射到新的 PNG 预设。
 *
 * v16 及以前，角色头像来自 `tools/gen_avatars.py` 那批矢量图（`m1..m4 / f1..f4 /
 * n1..n2`），以及更早的数字下标（`0..3`）。这批资源已删除，只留 5 张 PNG 插画：
 * 男 `m1/m2`、女 `f1/f2`、中性 `bunny`。迁移在 **v16→v17** 那一刻执行一次
 * （见 `AppDatabase.MIGRATION_16_17`），结束后冷启动不再扫描。
 *
 * 口径：
 * - **按性别分组**：角色档案里明确设了性别就按它；没设就用旧头像 key 的前缀
 *   （`m`→男、`f`→女，其余→中性）推断——和 `Gender.fromAvatar` 同一套规则。
 *   男只在 `m1/m2` 里选，女只在 `f1/f2` 里选，中性 / 秘密 / 自定义都是 `bunny`。
 * - **随机但稳定**：以角色 id 作种子，同一角色每次算出的结果一致（迁移幂等），
 *   不同角色又散得开，不会全员挤成同一张。
 * - **不碰用户自己的图**：`file:` 开头的裁剪图、分享导入的绝对路径 / `content:`
 *   一律原样保留——那是用户挑的，替他换掉就丢了。
 * - 空引用（`null` / `""`）也分配一张：既然是给存量用户补头像，就别留空。
 */
object AvatarMigrator {

    private val json = Json { ignoreUnknownKeys = true }

    private val MALE_KEYS = listOf("m1", "m2")
    private val FEMALE_KEYS = listOf("f1", "f2")
    private const val NEUTRAL_KEY = "bunny"

    /**
     * 算出一条角色记录迁移后该用的头像 key。
     *
     * [avatarRef] 旧头像引用，[personalityJson] 角色档案 JSON，[companionId] 角色 id。
     * 返回 `null` 表示**不需要迁移**（用户自定义图片）。抽成纯函数便于 JVM 单测。
     */
    fun plan(avatarRef: String?, personalityJson: String, companionId: Long): String? {
        val ref = avatarRef?.trim().orEmpty()
        if (isUserImage(ref)) return null

        val gender = resolveGender(ref, personalityJson)
        val pool = when (gender) {
            Gender.MALE -> MALE_KEYS
            Gender.FEMALE -> FEMALE_KEYS
            // 秘密 / 自定义 / 推断不出：不替角色假定性别，统一给中性兔子
            Gender.CUSTOM, Gender.SECRET -> listOf(NEUTRAL_KEY)
        }
        return pool[Random(companionId).nextInt(pool.size)]
    }

    /** 用户自己上传 / 分享导入的图片，不是预设 key，迁移不能动。 */
    private fun isUserImage(ref: String): Boolean =
        ref.startsWith("file:", ignoreCase = true) ||
            ref.startsWith("content:", ignoreCase = true) ||
            ref.startsWith("/") ||
            ref.contains('/')

    /**
     * 性别口径：档案里明确写了就用档案（MALE / FEMALE 才作数，CUSTOM / SECRET
     * 交给中性池）；没写则按旧头像 key 前缀推断，和 `Gender.fromAvatar` 一致。
     */
    private fun resolveGender(ref: String, personalityJson: String): Gender {
        val raw = runCatching {
            (json.parseToJsonElement(personalityJson) as? JsonObject)
                ?.get(RelationProfile.KEY_COMPANION_GENDER)
                ?.jsonPrimitive?.content
        }.getOrNull().orEmpty()

        // 档案里写了性别（含 SECRET / CUSTOM）就是用户明确的选择，照它办，
        // 别再拿旧头像前缀去覆盖——「秘密 / 自定义」按中性处理。
        // 只有压根没存过这个键的老数据，才回退到前缀推断。
        if (raw.isNotBlank()) return Gender.fromKey(raw)
        return Gender.fromAvatar(ref)
    }

    /** 在 Room Migration 内调用：用原生 SQL 逐条重映射，不经过 DAO。 */
    fun migrate(db: SupportSQLiteDatabase) {
        val cursor = db.query(
            "SELECT id, avatarUri, personalityJson FROM companions",
        )
        val rows = ArrayList<Triple<Long, String?, String>>()
        cursor.use { c ->
            while (c.moveToNext()) {
                rows += Triple(
                    c.getLong(c.getColumnIndexOrThrow("id")),
                    c.getString(c.getColumnIndexOrThrow("avatarUri")),
                    c.getString(c.getColumnIndexOrThrow("personalityJson")),
                )
            }
        }
        rows.forEach { (id, ref, profile) ->
            val next = plan(ref, profile, id) ?: return@forEach
            if (next == ref) return@forEach
            db.execSQL(
                "UPDATE companions SET avatarUri = ? WHERE id = ?",
                arrayOf<Any>(next, id),
            )
        }
    }
}
