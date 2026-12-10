package com.liblib.webui.data

import org.json.JSONObject

/**
 * 拼阿里云 OSS 服务端缩放参数，得到预览图（SD 页面同款逻辑，见页面 _app chunk 的 ep 函数）。
 * 页面从不直接加载原图：缩略 w_108、点开预览 w_640、format webp —— 几百 KB 级别。
 * 不带参数的是全尺寸原图 PNG（2.7~7.7MB），下载慢且可能有非会员限制。
 *
 * @param width 缩放宽度，与页面一致用 640
 */
fun ossPreview(url: String, width: Int = 640): String {
    if (url.isBlank()) return url
    // 页面白名单：只有 .liblib.cloud / .liblib.art 域名走 OSS 处理
    if (!url.contains(".liblib.cloud") && !url.contains(".liblib.art")) return url
    if (url.contains("x-oss-process")) return url  // 已带参数不重复拼
    val sep = if (url.contains("?")) "&" else "?"
    val isGif = url.substringBefore('?').endsWith(".gif", ignoreCase = true)
    // 页面逻辑：gif 不转 webp（会变静态），只缩放
    return if (isGif) {
        "$url${sep}x-oss-process=image/resize,w_$width,m_lfit"
    } else {
        "$url${sep}x-oss-process=image/resize,w_$width,m_lfit/format,webp"
    }
}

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

/** 图库（历史生成图片）条目 —— 来自 /gateway/sd-api/generate/image/history */
data class GalleryItem(
    val id: String,
    val generateId: String,
    val outputId: String,
    /** 原图 URL（originalImageId，优先展示） */
    val imgUrl: String,
    /** 带水印 URL（imageId，加载失败时回退） */
    val wmUrl: String,
    val width: Int,
    val height: Int,
    val createTime: String,
    /** 完整任务参数 JSON 字符串（含 checkpointId/text2img/additionalNetwork） */
    val taskParam: String,
    /** 备用扁平参数 JSON 字符串 */
    val param: String
) {
    val hasParams: Boolean get() = taskParam.isNotBlank() || param.isNotBlank()

    companion object {
        fun fromJson(o: JSONObject): GalleryItem {
            val orig = o.optString("originalImageId")
            val wm = o.optString("imageId")
            return GalleryItem(
                id = o.optString("id"),
                generateId = o.optString("generateId"),
                outputId = o.optString("outputId"),
                imgUrl = orig.ifBlank { wm },
                wmUrl = wm,
                width = o.optInt("width"),
                height = o.optInt("height"),
                createTime = o.optString("createTime").ifBlank { o.optString("createTimeStr") },
                taskParam = o.optString("taskParam"),
                param = o.optString("param")
            )
        }
    }
}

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
    val loras: List<LoraItem> = emptyList(),
    // ---- 高分辨率（HiRes Fix）----
    val hiResFix: Boolean = false,
    val hiresSteps: Int = 30,
    val denoisingStrength: Double = 0.75,
    val upscaleBy: Double = 2.0,
    /**
     * 上次任务 text2img 的其余字段全量保留（clipSkip/seedExtra/quality/samplingMethod/
     * hiResFixInfo.upscaler 等），提交时以 JSON 克隆为底、UI 字段覆盖 —— 保证历史参数不丢。
     */
    val text2imgExtras: JSONObject = JSONObject()
)

/**
 * 账户算力/积分信息 —— 来自 GET /api/www/member/account 的 data + data.attr。
 * liblib 网页端「可用算力」即用户口中的「可用积分」，UI 展示 usablePower。
 */
data class AccountInfo(
    val accountLevelName: String,   // 会员等级名，如「非会员」「VIP」
    val usablePower: Int,           // 剩余可用积分（算力），UI 主展示值
    val totalPower: Int,            // 总积分
    val usedPower: Int,             // 已用积分
    val freeUsablePower: Int,       // 免费可用积分
    val rechargeUsablePower: Int    // 充值可用积分
) {
    companion object {
        fun fromJson(data: JSONObject): AccountInfo {
            val attr = data.optJSONObject("attr") ?: JSONObject()
            return AccountInfo(
                accountLevelName = data.optString("accountLevelName").ifBlank { "未知" },
                usablePower = attr.optInt("usablePower", 0),
                totalPower = attr.optInt("totalPower", 0),
                usedPower = attr.optInt("usedPower", 0),
                freeUsablePower = attr.optInt("freeUsablePower", 0),
                rechargeUsablePower = attr.optInt("rechargeUsablePower", 0)
            )
        }
    }
}

/** 任务列表/进度项（只取 UI 需要的字段，保留原始 JSON） */
data class TaskInfo(
    val generateId: String,
    val subStatus: Int,
    val percent: Int,
    val currentSteps: Int,
    val totalStep: Int,
    val estTimeLeft: Int,
    var statusMsg: String,
    var errMsg: String,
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
            var taskInfo= TaskInfo(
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
            if ("null".equals(taskInfo.statusMsg)){
                taskInfo.statusMsg =""
            }
            if ("null".equals(taskInfo.errMsg)){
                taskInfo.errMsg =""
            }
            return taskInfo
        }
    }
}
