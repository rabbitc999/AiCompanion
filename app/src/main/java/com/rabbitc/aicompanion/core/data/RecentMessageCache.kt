package com.rabbitc.aicompanion.core.data

import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 聊天记录首屏缓存：进程级内存，预加载每个会话最近 [PRELOAD_LIMIT] 条消息。
 *
 * 定位是**「第一帧加速」，不是数据源真相**：
 * - 冷启动 / 首次打开某会话时，聊天页和查找页先用这里的快照立刻渲染，
 *   随后 Room 的真实查询（Flow 或全量）回来覆盖——写操作不用同步缓存，
 *   因此绝不会出现「已删消息还显示」「旧内容停留」这类一致性问题。
 * - 缓存只读不写；会话被删 / 记录被清后，残留快照只会多闪一帧，Room 覆盖即消失。
 *
 * 预加载时机：启动页展示期间后台 `preload`，不阻塞 UI。
 */
object RecentMessageCache {

    /** 每个会话预加载的消息条数。 */
    const val PRELOAD_LIMIT = 40

    /** conversationId → 最近 [PRELOAD_LIMIT] 条（按显示顺序：时间升序、同刻按 id 升序）。 */
    private val cache = LinkedHashMap<Long, List<MessageEntity>>()

    /**
     * 纯函数：从「按时间倒序」的 [latest]（DAO getLatest 的返回）里取最近 [limit] 条并翻正序。
     * 单独拎出来给 JVM 单测锁定口径，不依赖 Android。
     */
    fun keepLatest(latest: List<MessageEntity>, limit: Int = PRELOAD_LIMIT): List<MessageEntity> =
        latest.take(limit).asReversed()

    /**
     * 后台预加载所有会话的最近 [PRELOAD_LIMIT] 条。
     * 单聊一段会话、群聊一段会话，都按 conversationId 存，天然覆盖两类。
     */
    suspend fun preload(db: AppDatabase) = withContext(Dispatchers.IO) {
        val conversations = db.conversationDao().getAllForPreload()
        for (conv in conversations) {
            val rows = db.messageDao().getLatest(conv.id, PRELOAD_LIMIT)
            cache[conv.id] = keepLatest(rows)
        }
    }

    /** 取某会话的首帧快照；未预热返回 null。返回副本，避免调用方改动缓存内部。 */
    fun seed(conversationId: Long): List<MessageEntity>? = cache[conversationId]?.toList()
}
