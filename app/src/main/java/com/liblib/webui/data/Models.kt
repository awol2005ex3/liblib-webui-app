package com.liblib.webui.data

import org.json.JSONObject

/** 模型（底模/LoRA）搜索结果项 */
data class ModelItem(
    val modelVersionId: Long,
    val modelId: Long,
    val modelName: String,
    val modelVersionName: String,
    val cover: String,
    val baseType: Int,
    val triggerWord: String,
    val suffix: String,
    val defaultModel: Boolean
) {
    val displayLabel: String get() = "${modelName}_${modelVersionName}.${suffix}"

    companion object {
        fun fromJson(o: JSONObject): ModelItem = ModelItem(
            modelVersionId = o.optLong("modelVersionId"),
            modelId = o.optLong("modelId"),
            modelName = o.optString("modelName"),
            modelVersionName = o.optString("modelVersionName"),
            cover = o.optString("cover"),
            baseType = o.optInt("baseType"),
            triggerWord = o.optString("triggerWord"),
            suffix = o.optString("suffix"),
            defaultModel = o.optBoolean("defaultModel")
        )
    }
}

/** 已选中的 LoRA（UI 展示与提交共用） */
data class LoraItem(
    val modelVersionId: Long,
    val modelName: String,
    val modelVersionName: String,
    val weight: Float,
    val triggerWord: String,
    val cover: String,
    val baseType: Int
)

/** 文生图参数 */
data class GenerateParams(
    val prompt: String = "",
    val negativePrompt: String = "",
    val checkpointVersionId: Long = 0,
    val checkpointName: String = "",
    val width: Int = 1024,
    val height: Int = 1024,
    val steps: Int = 30,
    val cfgScale: Double = 3.5,
    val seed: Long = -1,
    val imgCount: Int = 1,
    val loras: List<LoraItem> = emptyList()
)

/** 任务列表/进度项（只取 UI 需要的字段，保留原始 JSON） */
data class TaskInfo(
    val generateId: String,
    val subStatus: Int,
    val percent: Int,
    val currentSteps: Int,
    val totalStep: Int,
    val estTimeLeft: Int,
    val statusMsg: String,
    val errMsg: String,
    val subTypeName: String,
    val imageUrls: List<String>,
    val raw: JSONObject
) {
    val isActive: Boolean get() = subStatus < 2 && imageUrls.isEmpty()
    val isDone: Boolean get() = imageUrls.isNotEmpty()

    companion object {
        fun fromJson(o: JSONObject): TaskInfo {
            val images = ArrayList<String>()
            val arr = o.optJSONArray("images")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val img = arr.optJSONObject(i) ?: continue
                    val url = when {
                        img.optString("previewPath").isNotBlank() -> img.optString("previewPath")
                        img.optString("storagePath").isNotBlank() ->
                            "https://liblibai-tmp-image.liblib.cloud/" + img.optString("storagePath")
                        else -> ""
                    }
                    if (url.isNotBlank()) images.add(url)
                }
            }
            return TaskInfo(
                generateId = o.optString("generateId"),
                subStatus = o.optInt("subStatus", -1),
                percent = o.optInt("percentCompleted", 0),
                currentSteps = o.optInt("currentSteps", 0),
                totalStep = o.optInt("totalStep", 0),
                estTimeLeft = o.optInt("estTimeLeft", 0),
                statusMsg = o.optString("statusMsg") ?: "",
                errMsg = (o.optString("errorMsg") ?: "").ifBlank { o.optString("statusMsg") ?: "" },
                subTypeName = o.optString("subTypeName") ?: "",
                imageUrls = images,
                raw = o
            )
        }
    }
}
