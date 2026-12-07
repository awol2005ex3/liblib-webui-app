package com.liblib.webui.data

import android.content.Context
import android.content.SharedPreferences
import com.liblib.webui.log.LogStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * 上次绘图参数持久化：进程被杀/页面刷新都不会丢（解决"切走回来要重填"的痛点）。
 * 同时支持从服务端任务的 geniusPayload 还原参数。
 */
class ParamsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("generate_params", Context.MODE_PRIVATE)

    fun save(p: GenerateParams) {
        val json = JSONObject()
            .put("prompt", p.prompt)
            .put("negativePrompt", p.negativePrompt)
            .put("checkpointVersionId", p.checkpointVersionId)
            .put("checkpointName", p.checkpointName)
            .put("width", p.width)
            .put("height", p.height)
            .put("steps", p.steps)
            .put("cfgScale", p.cfgScale)
            .put("seed", p.seed)
            .put("imgCount", p.imgCount)
            .put("loras", JSONArray().apply {
                p.loras.forEach { l ->
                    put(JSONObject()
                        .put("modelVersionId", l.modelVersionId)
                        .put("modelName", l.modelName)
                        .put("modelVersionName", l.modelVersionName)
                        .put("weight", l.weight.toDouble())
                        .put("triggerWord", l.triggerWord)
                        .put("cover", l.cover)
                        .put("baseType", l.baseType))
                }
            })
        prefs.edit().putString(KEY, json.toString()).apply()
        // 不在此处打日志：输入过程中会高频调用，避免刷屏；提交时由 VM 统一记录参数
    }

    fun load(): GenerateParams? {
        val s = prefs.getString(KEY, null) ?: return null
        return try {
            fromJson(JSONObject(s)).also {
                LogStore.d("ParamsStore", "恢复本地参数: ckpt=${it.checkpointVersionId} loras=${it.loras.size}")
            }
        } catch (t: Exception) {
            LogStore.e("ParamsStore", "参数解析失败", t)
            null
        }
    }

    fun hasSaved(): Boolean = prefs.contains(KEY)

    companion object {
        private const val KEY = "last_params"

        fun fromJson(o: JSONObject): GenerateParams {
            val loras = ArrayList<LoraItem>()
            val arr = o.optJSONArray("loras") ?: o.optJSONArray("additionalNetwork")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val l = arr.optJSONObject(i) ?: continue
                    loras.add(
                        LoraItem(
                            modelVersionId = l.optLong("modelVersionId").takeIf { it != 0L }
                                ?: l.optLong("modelId"),
                            modelName = l.optString("modelName"),
                            modelVersionName = l.optString("modelVersionName"),
                            weight = when (val w = l.opt("weight")) {
                                is Number -> w.toFloat()
                                else -> 1f
                            },
                            triggerWord = l.optString("triggerWord").ifBlank {
                                l.optString("trigger_word")
                            },
                            cover = l.optString("url").ifBlank { l.optString("cover") },
                            baseType = l.optInt("baseType")
                        )
                    )
                }
            }
            return GenerateParams(
                prompt = o.optString("prompt"),
                negativePrompt = o.optString("negativePrompt"),
                checkpointVersionId = o.optLong("checkpointVersionId").takeIf { it != 0L }
                    ?: o.optLong("checkpointId"),
                checkpointName = o.optString("checkpointName"),
                width = o.optInt("width", 1024),
                height = o.optInt("height", 1024),
                steps = o.optInt("steps").takeIf { it != 0 }
                    ?: o.optInt("samplingStep", 30),
                cfgScale = when (val c = o.opt("cfgScale")) {
                    is Number -> c.toDouble()
                    else -> (o.optDouble("cfgScale", 3.5))
                },
                seed = o.optLong("seed", -1),
                imgCount = o.optInt("imgCount").takeIf { it != 0 }
                    ?: o.optInt("count", 1),
                loras = loras
            )
        }

        /**
         * 从服务端任务的 geniusPayload（上次真实提交的完整请求体）还原参数。
         * 结构: {checkpointId, text2img:{...}, additionalNetwork:[...]}
         */
        fun fromGeniusPayload(payload: JSONObject): GenerateParams {
            val t2i = payload.optJSONObject("text2img") ?: JSONObject()
            val merged = JSONObject()
                .put("checkpointId", payload.optLong("checkpointId"))
                .put("checkpointName", payload.optString("checkPointName"))
                .put("prompt", t2i.optString("prompt").ifBlank {
                    payload.optString("originalPrompt")
                })
                .put("negativePrompt", t2i.optString("negativePrompt"))
                .put("width", t2i.optInt("width", 1024))
                .put("height", t2i.optInt("height", 1024))
                .put("samplingStep", t2i.optInt("samplingStep", 30))
                .put("cfgScale", t2i.opt("cfgScale") ?: 3.5)
                .put("seed", t2i.opt("seed") ?: -1)
                .put("imgCount", t2i.optInt("imgCount", 1))
                .put("loras", payload.optJSONArray("additionalNetwork") ?: JSONArray())
            return fromJson(merged)
        }

        fun parseGeniusPayload(raw: String): JSONObject? = try {
            JSONObject(raw)
        } catch (_: Exception) {
            null
        }
    }
}
