package com.liblib.webui.data

import android.content.Context
import com.liblib.webui.log.LogStore
import org.json.JSONObject

/**
 * LoRA/模型缩略图（cover）缓存：避免每次从历史参数恢复时都调用模型搜索 API。
 * 缓存有效期 10 天；过期后重新搜索补全。
 * 存储格式: {modelVersionId: {cover: "url", ts: 毫秒时间戳}}
 */
class ModelCoverCache(context: Context) {

    private val prefs = context.getSharedPreferences("model_cover_cache", Context.MODE_PRIVATE)

    /** 缓存有效期：10 天 */
    private val maxAgeMs = 10L * 24 * 60 * 60 * 1000

    /** 查询缓存的 cover URL，未命中或过期返回 null */
    fun get(modelVersionId: Long): String? {
        val raw = prefs.getString(modelVersionId.toString(), null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val ts = obj.optLong("ts", 0)
            if (System.currentTimeMillis() - ts > maxAgeMs) {
                null  // 过期
            } else {
                obj.optString("cover").ifBlank { null }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 写入缓存 */
    fun put(modelVersionId: Long, cover: String) {
        if (cover.isBlank()) return
        val obj = JSONObject()
            .put("cover", cover)
            .put("ts", System.currentTimeMillis())
        prefs.edit().putString(modelVersionId.toString(), obj.toString()).apply()
    }

    /** 批量查询：返回需要搜索补全的 modelVersionId 列表 */
    fun getMissing(ids: List<Long>): List<Long> =
        ids.filter { get(it) == null }

    /** 清理过期条目（可选调用，避免 SharedPreferences 无限增长） */
    fun prune() {
        val now = System.currentTimeMillis()
        val keys = prefs.all.keys
        val toRemove = mutableListOf<String>()
        for (key in keys) {
            val raw = prefs.getString(key, null) ?: continue
            try {
                val ts = JSONObject(raw).optLong("ts", 0)
                if (now - ts > maxAgeMs) toRemove.add(key)
            } catch (e: Exception) {
                toRemove.add(key)  // 损坏数据也清理
            }
        }
        if (toRemove.isNotEmpty()) {
            prefs.edit().apply {
                toRemove.forEach { remove(it) }
            }.apply()
            LogStore.d(TAG, "清理过期 cover 缓存: ${toRemove.size} 条")
        }
    }

    companion object {
        private const val TAG = "CoverCache"
    }
}