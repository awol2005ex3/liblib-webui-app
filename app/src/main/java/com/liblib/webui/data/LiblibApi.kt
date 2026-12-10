package com.liblib.webui.data

import com.liblib.webui.log.LogStore
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * liblib SD 文生图接口封装（全部接口来自对 https://www.liblib.art/sd 页面源码与实际请求的分析）。
 *
 *  POST /gateway/sd-api/model/search                  模型搜索 modelTypeId: 1=Checkpoint 5=LORA 11=VAE
 *  POST /gateway/sd-api/generate/image                提交生图任务
 *  POST /gateway/sd-api/generate/progress/msg/v3      任务列表 {pageNo,pageSize,bizType:"SD"}
 *  POST /gateway/sd-api/generate/progress/msg/v3/{id} 单任务进度 {flag:0}
 *  POST /gateway/sd-api/generate/stop-anyway          取消任务 {generateId}
 */
object LiblibApi {

    private const val TAG = "LiblibApi"

    const val MODEL_TYPE_CKPT = 1
    const val MODEL_TYPE_LORA = 5

    private val session: SessionStore get() = AppServices.session

    // ---------- 账户积分 / 算力 ----------

    /**
     * 查询剩余可用积分（算力）。
     * GET https://api2.liblib.art/api/www/member/account?isApp=false
     * 响应 data.accountLevelName + data.attr.{usablePower,totalPower,usedPower,freeUsablePower,rechargeUsablePower}
     * （chrome-devtools 实测 2026-12-10：可用算力在 data.attr.usablePower）
     */
    fun accountInfo(): AccountInfo {
        val json = ApiClient.getJson("/api/www/member/account?isApp=false", session)
        val data = json.optJSONObject("data") ?: JSONObject()
        val info = AccountInfo.fromJson(data)
        LogStore.i(TAG, "账户积分: ${info.accountLevelName} 可用=${info.usablePower} " +
            "总=${info.totalPower} 已用=${info.usedPower} 免费=${info.freeUsablePower} 充值=${info.rechargeUsablePower}")
        return info
    }

    // ---------- 模型列表 ----------

    fun searchModels(keyword: String, modelTypeId: Int, subscribeType: Int = 1): List<ModelItem> {
        val body = JSONObject()
            .put("keyword", keyword)
            .put("modelTypeId", modelTypeId)
            .put("subscribeType", subscribeType)
        val json = ApiClient.postJson("/gateway/sd-api/model/search", body, session)
        val data = json.opt("data")
        val list = ArrayList<ModelItem>()
        when (data) {
            is JSONArray -> for (i in 0 until data.length()) {
                data.optJSONObject(i)?.let { list.add(ModelItem.fromJson(it)) }
            }
            is JSONObject -> {
                // 兼容 {data:{list:[...]}} 结构
                val arr = data.optJSONArray("list") ?: data.optJSONArray("data")
                if (arr != null) for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { list.add(ModelItem.fromJson(it)) }
                }
            }
        }
        LogStore.d(TAG, "searchModels type=$modelTypeId keyword='$keyword' -> ${list.size} items")
        return list
    }

    // ---------- 提交生图 ----------

    /**
     * 构造文生图提交 body。
     * 结构复刻自页面真实任务的 frontCustomerReq.geniusPayload（已被服务端接受的完整请求体）。
     */
    fun buildTxt2ImgPayload(p: GenerateParams): JSONObject {
        val frontId = UUID.randomUUID().toString()
        val triggerWords = p.loras
            .map { it.triggerWord.trim() }
            .filter { it.isNotBlank() }
            .joinToString(",")

        // 以历史任务的 text2img 全量字段为底（clipSkip/samplingMethod/quality/hiResFixInfo 等不丢），
        // UI 控制的字段覆盖写入
        val text2img = try {
            JSONObject(p.text2imgExtras.toString())
        } catch (e: Exception) {
            JSONObject()
        }
        if (!text2img.has("samplingMethod")) text2img.put("samplingMethod", 1)  // 站点默认 Euler
        if (!text2img.has("quality")) text2img.put("quality", "1")
        if (!text2img.has("clipSkip")) text2img.put("clipSkip", 2)
        text2img.put("prompt", p.prompt)
        text2img.put("negativePrompt", p.negativePrompt)
        text2img.put("original_prompt", p.prompt)
        text2img.put("samplingStep", p.steps)
        text2img.put("width", p.width)
        text2img.put("height", p.height)
        text2img.put("imgCount", p.imgCount)
        text2img.put("cfgScale", p.cfgScale)
        text2img.put("seed", p.seed)
        if (text2img.has("batchCount")) text2img.put("batchCount", p.imgCount)
        if (text2img.has("batchSize")) text2img.put("batchSize", p.imgCount)
        // 高分辨率（HiRes Fix）
        text2img.put("hiResFix", if (p.hiResFix) 1 else 0)
        text2img.put("hiresSteps", p.hiresSteps)
        text2img.put("denoisingStrength", p.denoisingStrength)
        val hri = try {
            text2img.optJSONObject("hiResFixInfo")?.toString()?.let { JSONObject(it) }
                ?: JSONObject()
        } catch (e: Exception) {
            JSONObject()
        }
        hri.put("upscaleBy", p.upscaleBy)
        hri.put("resizeWidth", (p.width * p.upscaleBy).toInt())
        hri.put("resizeHeight", (p.height * p.upscaleBy).toInt())
        if (!hri.has("upscaler")) hri.put("upscaler", 16)  // 无历史值时用常见 4x 放大模型 id
        text2img.put("hiResFixInfo", hri)

        val additionalNetwork = JSONArray()
        for (lora in p.loras) {
            val item = JSONObject()
                .put("modelId", lora.modelVersionId)
                .put("type", 0)
                .put("weight", lora.weight.toDouble())
                .put("modelName", lora.modelName)
                .put("modelVersionName", lora.modelVersionName)
                .put("triggerWord", lora.triggerWord)
                .put("url", lora.cover)
                .put("trigger_word", lora.triggerWord)
            if (lora.triggerWord.isNotBlank()) {
                item.put("selectedTriggerWords", JSONArray().put(lora.triggerWord))
            } else {
                item.put("selectedTriggerWords", JSONArray())
            }
            additionalNetwork.put(item)
        }

        val frontCustomerReq = JSONObject()
            .put("frontId", frontId)
            .put("windowId", "")
            .put("tabType", "txt2img")
            .put("conAndSegAndGen", "gen")

        return JSONObject()
            .put("checkpointId", p.checkpointVersionId)
            .put("promptMagic", 0)
            .put("generateType", 21)           // 21 = 文生图
            .put("frontCustomerReq", frontCustomerReq)
            .put("originalPrompt", p.prompt)
            .put("triggerWords", triggerWords)
            .put("text2img", text2img)
            .put("additionalNetwork", additionalNetwork)
            .put("taskQueuePriority", 1)
    }

    /**
     * 提交生图，返回响应原始 JSON。
     * 响应结构站点未公开，这里对常见位置做 generateId 提取（见 [extractGenerateId]）。
     */
    fun submitGenerate(payload: JSONObject): JSONObject {
        LogStore.d(TAG, "submitGenerate checkpointId=${payload.opt("checkpointId")} " +
            "generateType=${payload.opt("generateType")} " +
            "loras=${payload.optJSONArray("additionalNetwork")?.length() ?: 0}")
        return ApiClient.postJson("/gateway/sd-api/generate/image", payload, session)
    }

    /** 从提交响应里尽力提取 generateId */
    fun extractGenerateId(resp: JSONObject): String? {
        val candidates = listOf(
            resp.optJSONObject("data")?.opt("generateId"),
            resp.opt("generateId"),
            resp.optJSONObject("data")?.opt("taskId"),
            resp.opt("taskId"),
            resp.optJSONObject("data")?.opt("id"),
            resp.opt("id"),
            resp.opt("data")?.takeIf { it is String || it is Number }
        )
        for (c in candidates) {
            val s = c?.toString() ?: continue
            if (s.isNotBlank() && s != "null" && s.length >= 3) return s
        }
        return null
    }

    // ---------- 任务列表 / 进度 ----------

    fun taskList(pageNo: Int = 1, pageSize: Int = 10): List<TaskInfo> {
        val body = JSONObject()
            .put("pageNo", pageNo)
            .put("pageSize", pageSize)
            .put("bizType", "SD")
        val json = ApiClient.postJson("/gateway/sd-api/generate/progress/msg/v3", body, session)
        val list = ArrayList<TaskInfo>()
        val data = json.opt("data")
        if (data is JSONArray) {
            for (i in 0 until data.length()) {
                data.optJSONObject(i)?.let { list.add(TaskInfo.fromJson(it)) }
            }
        }
        LogStore.d(TAG, "taskList -> ${list.size} tasks: " +
            list.joinToString { "${it.generateId}(sub=${it.subStatus},${it.percent}%,img=${it.imageUrls.size})" })
        return list
    }

    fun taskProgress(generateId: String): TaskInfo {
        val body = JSONObject().put("flag", 0)
        val json = ApiClient.postJson(
            "/gateway/sd-api/generate/progress/msg/v3/$generateId", body, session
        )
        val data = json.opt("data")
        if (data is JSONObject) {
            val info = TaskInfo.fromJson(data)
            LogStore.d(TAG, "progress[$generateId] sub=${info.subStatus} percent=${info.percent} " +
                "steps=${info.currentSteps}/${info.totalStep} est=${info.estTimeLeft}s " +
                "img=${info.imageUrls.size} msg='${info.statusMsg}' err='${info.errMsg}'")
            return info
        }
        LogStore.w(TAG, "progress[$generateId] data 不是对象: ${ApiClient.truncate(json.toString(), 300)}")
        throw ApiException(-1, "进度响应异常")
    }

    // ---------- 图库（历史参数） ----------

    /**
     * 图库历史列表。
     * POST /gateway/sd-api/generate/image/history {pageNo,pageSize}
     * -> data: {list:[{id,generateId,outputId,imageId,url,width,height,createTime,taskParam,param,...}],total,hasMore}
     */
    fun imageHistory(pageNo: Int = 1, pageSize: Int = 18): Pair<List<GalleryItem>, Boolean> {
        val body = JSONObject()
            .put("pageNo", pageNo)
            .put("pageSize", pageSize)
        val json = ApiClient.postJson("/gateway/sd-api/generate/image/history", body, session)
        val data = json.optJSONObject("data") ?: JSONObject()
        val list = ArrayList<GalleryItem>()
        val arr = data.optJSONArray("list")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(GalleryItem.fromJson(it)) }
            }
        }
        val hasMore = data.optBoolean("hasMore", false) ||
            (data.optInt("total", 0) > pageNo * pageSize)
        LogStore.d(TAG, "imageHistory page=$pageNo -> ${list.size} items hasMore=$hasMore " +
            "total=${data.optInt("total", -1)}")
        return list to hasMore
    }

    /**
     * 删除图库图片。站点图库页「删除」实际调用：
     * POST /gateway/sd-api/generate/image/delete  body={"idList":["<GalleryItem.id>"]}
     * （chrome-devtools 实测：code=0 data=true；注意不是 gen/tool/gen/img/del，也不用 outputId）
     */
    fun deleteImage(item: com.liblib.webui.data.GalleryItem): JSONObject {
        val idList = org.json.JSONArray().put(item.id)
        val body = JSONObject().put("idList", idList)
        val json = ApiClient.postJson("/gateway/sd-api/generate/image/delete", body, session)
        LogStore.i(TAG, "deleteImage id=${item.id} -> code=${json.optInt("code")} data=${json.optString("data")} msg=${json.optString("msg")}")
        return json
    }

    /** 解析图库条目的 taskParam，返回可直接灌入 UI 的参数 */
    fun paramsFromGallery(item: com.liblib.webui.data.GalleryItem): GenerateParams? {
        if (item.taskParam.isNotBlank()) {
            try {
                val payload = JSONObject(item.taskParam)
                val p = ParamsStore.fromGeniusPayload(payload)
                LogStore.i(TAG, "从图库 taskParam 还原参数: genId=${item.generateId} " +
                    "ckpt=${p.checkpointVersionId} loras=${p.loras.size} ${p.width}x${p.height}")
                return p
            } catch (t: Exception) {
                LogStore.w(TAG, "taskParam 解析失败，尝试 param: ${t.message}")
            }
        }
        if (item.param.isNotBlank()) {
            try {
                val flat = JSONObject(item.param)
                val merged = JSONObject()
                    .put("checkpointId", flat.optLong("checkpointId"))
                    .put("prompt", flat.optString("prompt"))
                    .put("negativePrompt", flat.optString("negativePrompt"))
                    .put("width", flat.optInt("width", 1024))
                    .put("height", flat.optInt("height", 1024))
                    .put("samplingStep", flat.optInt("samplingStep", 30))
                    .put("cfgScale", flat.opt("cfgScale") ?: 3.5)
                    .put("seed", flat.opt("seed") ?: -1)
                    .put("imgCount", flat.optInt("imgCount", flat.optInt("batchCount", 1)))
                val p = ParamsStore.fromGeniusPayload(merged)
                LogStore.i(TAG, "从图库 param 还原参数(无LoRA): genId=${item.generateId}")
                return p
            } catch (t: Exception) {
                LogStore.e(TAG, "param 解析失败", t)
            }
        }
        return null
    }

    // ---------- 取消 ----------

    fun cancelTask(generateId: String): JSONObject {
        val body = JSONObject().put("generateId", generateId)
        val json = ApiClient.postJson("/gateway/sd-api/generate/stop-anyway", body, session)
        LogStore.i(TAG, "cancelTask[$generateId] -> ${json.opt("data")}")
        return json
    }
}
