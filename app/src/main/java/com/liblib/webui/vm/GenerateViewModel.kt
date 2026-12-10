package com.liblib.webui.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.liblib.webui.data.AccountInfo
import com.liblib.webui.data.ApiException
import com.liblib.webui.data.AppServices
import com.liblib.webui.data.GalleryDownloader
import com.liblib.webui.data.GenerateParams
import com.liblib.webui.data.GalleryItem
import com.liblib.webui.data.LiblibApi
import com.liblib.webui.data.LoraItem
import com.liblib.webui.data.ModelItem
import com.liblib.webui.data.ParamsStore
import com.liblib.webui.data.TaskInfo
import com.liblib.webui.log.LogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class UiState(
    val loggedIn: Boolean = false,
    /** 账户剩余可用积分（算力）；null 表示尚未加载/未登录 */
    val account: AccountInfo? = null,
    val accountLoading: Boolean = false,
    val params: GenerateParams = GenerateParams(),
    val paramsRestoredFromServer: Boolean = false,
    val ckptList: List<ModelItem> = emptyList(),
    val loraSearchResults: List<ModelItem> = emptyList(),
    val loadingModels: Boolean = false,
    val submitting: Boolean = false,
    val runningTask: TaskInfo? = null,
    val lastError: String? = null,
    val lastSubmitResp: String? = null,
    val resultImages: List<String> = emptyList(),
    val info: String? = null,
    val gallery: List<GalleryItem> = emptyList(),
    val galleryLoading: Boolean = false,
    val galleryHasMore: Boolean = false,
    val deletingId: String? = null,
    /** 图库多选勾选的图片 id */
    val selectedGalleryIds: Set<String> = emptySet(),
    /** 预览大图打包进度：已完成数 / 总数，null 表示未在下载 */
    val packageProgress: Pair<Int, Int>? = null,
    /** 打包完成待分享的 zip 文件 */
    val packageResult: java.io.File? = null
)

class GenerateViewModel : ViewModel() {

    private val session get() = AppServices.session
    private val paramsStore get() = AppServices.params

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var pollJob: Job? = null
    private var modelsJob: Job? = null
    private var trackedGenerateId: String? = null

    init {
        refreshLoginState()
        restoreParams()
        loadCheckpointList()
        resumeRunningTask()
        loadAccount()
    }

    fun refreshLoginState() {
        _state.update { it.copy(loggedIn = session.isLoggedIn) }
        LogStore.d(TAG, "登录状态: ${session.isLoggedIn}")
    }

    /** 加载剩余可用积分（算力），失败不打断主流程，仅记日志 */
    fun loadAccount() {
        if (!session.isLoggedIn) {
            _state.update { it.copy(account = null) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(accountLoading = true) }
            try {
                val info = withContext(Dispatchers.IO) { LiblibApi.accountInfo() }
                _state.update { it.copy(account = info, accountLoading = false) }
            } catch (t: Exception) {
                LogStore.w(TAG, "加载账户积分失败: ${t.message}")
                _state.update { it.copy(accountLoading = false) }
            }
        }
    }

    fun onLoginResult() {
        refreshLoginState()
        loadCheckpointList()
        resumeRunningTask()
        loadAccount()
    }

    fun onLogout() {
        session.clear()
        refreshLoginState()
        _state.update { it.copy(account = null) }
    }

    // ---------- 参数 ----------

    fun updateParams(transform: (GenerateParams) -> GenerateParams) {
        _state.update { it.copy(params = transform(it.params)) }
    }

    fun setLoras(loras: List<LoraItem>) = updateParams { it.copy(loras = loras) }

    /**
     * 补全 LoRA 预览图（cover）。
     * 从图库 taskParam 恢复的 LoRA 只有基础字段（无 url/cover），预览图为空。
     * 优先查本地缓存（10 天有效期），缓存未命中再用 modelName 搜索模型列表，匹配 modelVersionId 后回填 cover。
     */
    private fun fillLoraCovers() {
        val loras = _state.value.params.loras
        val missing = loras.filter { it.cover.isBlank() }
        if (missing.isEmpty()) return
        viewModelScope.launch {
            try {
                val coverCache = AppServices.coverCache
                val updated = loras.toMutableList()
                // 第一轮：查缓存，缓存命中的直接回填
                val stillMissing = mutableListOf<LoraItem>()
                for (lora in missing) {
                    val cached = coverCache.get(lora.modelVersionId)
                    if (cached != null) {
                        val idx = updated.indexOfFirst { it.modelVersionId == lora.modelVersionId }
                        if (idx >= 0) {
                            updated[idx] = updated[idx].copy(cover = cached)
                            LogStore.d(TAG, "缓存命中 LoRA cover: ${lora.modelName}")
                        }
                    } else {
                        stillMissing.add(lora)
                    }
                }
                // 缓存命中部分立即更新 UI
                if (updated != loras) {
                    setLoras(updated.toList())
                }
                // 第二轮：缓存未命中的，调用模型搜索 API 补全
                for (lora in stillMissing) {
                    val results = withContext(Dispatchers.IO) {
                        LiblibApi.searchModels(lora.modelName, LiblibApi.MODEL_TYPE_LORA)
                    }
                    // 优先精确匹配 modelVersionId，其次匹配 modelName
                    val match = results.firstOrNull { it.modelVersionId == lora.modelVersionId }
                        ?: results.firstOrNull { it.modelName == lora.modelName }
                    if (match != null) {
                        val idx = updated.indexOfFirst { it.modelVersionId == lora.modelVersionId }
                        if (idx >= 0) {
                            updated[idx] = updated[idx].copy(cover = match.cover)
                            coverCache.put(lora.modelVersionId, match.cover)
                            LogStore.d(TAG, "搜索补全 LoRA cover: ${lora.modelName} -> ${match.cover.take(60)}")
                        }
                    }
                }
                if (updated != loras) {
                    setLoras(updated.toList())
                    paramsStore.save(_state.value.params)
                }
            } catch (t: Exception) {
                LogStore.w(TAG, "补全 LoRA cover 失败: ${t.message}")
            }
        }
    }

    /** 本地优先（立即生效），本地没有时从服务端上次任务还原 */
    private fun restoreParams() {
        val local = paramsStore.load()
        if (local != null) {
            _state.update { it.copy(params = local) }
            LogStore.i(TAG, "使用本地保存的上次参数")
            // 本地持久化的 LoRA cover 可能为空（如从图库恢复后保存的），补全预览图
            fillLoraCovers()
        } else {
            LogStore.i(TAG, "本地无参数，尝试从服务端上次任务还原")
            viewModelScope.launch {
                try {
                    val tasks = withContext(Dispatchers.IO) { LiblibApi.taskList(1, 5) }
                    val payloadRaw = tasks.firstOrNull()
                        ?.raw?.optJSONObject("frontCustomerReq")?.optString("geniusPayload")
                    if (!payloadRaw.isNullOrBlank()) {
                        val payload = ParamsStore.parseGeniusPayload(payloadRaw)
                        if (payload != null) {
                            val p = ParamsStore.fromGeniusPayload(payload)
                            _state.update { it.copy(params = p, paramsRestoredFromServer = true) }
                            LogStore.i(TAG, "已从服务端上次任务还原参数: ckpt=${p.checkpointVersionId} loras=${p.loras.size}")
                            // 服务端 geniusPayload 中 LoRA 有 url 字段（=cover），但本地持久化恢复时可能丢失
                            fillLoraCovers()
                        }
                    }
                } catch (t: Exception) {
                    LogStore.w(TAG, "服务端参数还原失败: ${t.message}")
                }
            }
        }
    }

    fun persistParams() {
        paramsStore.save(_state.value.params)
    }

    // ---------- 模型 ----------

    fun loadCheckpointList() {
        if (!session.isLoggedIn) return
        modelsJob?.cancel()
        modelsJob = viewModelScope.launch {
            _state.update { it.copy(loadingModels = true) }
            try {
                val list = withContext(Dispatchers.IO) {
                    LiblibApi.searchModels("", LiblibApi.MODEL_TYPE_CKPT)
                }
                _state.update { s ->
                    var p = s.params
                    if (p.checkpointVersionId == 0L && list.isNotEmpty()) {
                        val def = list.firstOrNull { it.defaultModel } ?: list.first()
                        p = p.copy(
                            checkpointVersionId = def.modelVersionId,
                            checkpointName = def.displayLabel
                        )
                        paramsStore.save(p)
                    } else if (p.checkpointName.isBlank()) {
                        list.firstOrNull { it.modelVersionId == p.checkpointVersionId }?.let {
                            p = p.copy(checkpointName = it.displayLabel)
                        }
                    }
                    s.copy(ckptList = list, params = p, loadingModels = false)
                }
                LogStore.i(TAG, "底模列表加载完成: ${list.size} 个")
            } catch (t: Exception) {
                LogStore.e(TAG, "底模列表加载失败", t)
                _state.update { it.copy(loadingModels = false, lastError = "底模列表加载失败: ${t.message}") }
            }
        }
    }

    fun searchLoras(keyword: String) {
        if (!session.isLoggedIn) return
        // 空关键词不搜索，避免不填搜索词时自动拉出整个 LoRA 列表
        if (keyword.isBlank()) {
            LogStore.i(TAG, "LoRA 搜索关键词为空，已忽略")
            _state.update { it.copy(loraSearchResults = emptyList(), loadingModels = false) }
            return
        }
        viewModelScope.launch {
            try {
                _state.update { it.copy(loadingModels = true) }
                val list = withContext(Dispatchers.IO) {
                    LiblibApi.searchModels(keyword, LiblibApi.MODEL_TYPE_LORA)
                }
                _state.update { it.copy(loraSearchResults = list, loadingModels = false) }
                LogStore.d(TAG, "LoRA 搜索 '$keyword' -> ${list.size}")
            } catch (t: Exception) {
                LogStore.e(TAG, "LoRA 搜索失败", t)
                _state.update {
                    it.copy(loadingModels = false, lastError = "LoRA 搜索失败: ${t.message}")
                }
            }
        }
    }

    /** 清空 LoRA 搜索结果（打开搜索面板时调用，避免显示上一次的残留结果） */
    fun clearLoraSearchResults() {
        _state.update { it.copy(loraSearchResults = emptyList(), loadingModels = false) }
    }

    fun addLora(item: ModelItem) {
        val cur = _state.value.params.loras
        if (cur.any { it.modelVersionId == item.modelVersionId }) {
            _state.update { s -> s.copy(info = "LoRA 已存在: ${item.modelName}") }
            return
        }
        val lora = LoraItem(
            modelVersionId = item.modelVersionId,
            modelName = item.modelName,
            modelVersionName = item.modelVersionName,
            weight = 0.7f,
            triggerWord = item.triggerWord,
            cover = item.cover,
            baseType = item.baseType
        )
        setLoras(cur + lora)
        LogStore.i(TAG, "添加 LoRA #${cur.size + 1}: ${item.modelName}_${item.modelVersionName} (id=${item.modelVersionId})")
        persistParams()
    }

    fun removeLora(index: Int) {
        val cur = _state.value.params.loras.toMutableList()
        if (index in cur.indices) {
            val removed = cur.removeAt(index)
            setLoras(cur)
            LogStore.i(TAG, "移除 LoRA: ${removed.modelName}")
            persistParams()
        }
    }

    fun updateLoraWeight(index: Int, weight: Float) {
        val cur = _state.value.params.loras.toMutableList()
        if (index in cur.indices) {
            cur[index] = cur[index].copy(weight = weight)
            setLoras(cur)
        }
    }

    // ---------- 提交 / 轮询 / 取消 ----------

    fun submit() {
        val p = _state.value.params
        if (!session.isLoggedIn) {
            _state.update { it.copy(lastError = "请先登录") }
            return
        }
        if (p.prompt.isBlank()) {
            _state.update { it.copy(lastError = "请输入提示词") }
            return
        }
        if (p.checkpointVersionId == 0L) {
            _state.update { it.copy(lastError = "请选择底模") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(submitting = true, lastError = null, resultImages = emptyList()) }
            paramsStore.save(p)
            try {
                // 提交前先记录已有任务 ID，用于提交后 diff 定位新任务
                val beforeIds = try {
                    withContext(Dispatchers.IO) { LiblibApi.taskList(1, 10) }
                        .map { it.generateId }.toSet()
                } catch (_: Exception) {
                    emptySet()
                }
                val payload = LiblibApi.buildTxt2ImgPayload(p)
                LogStore.i(TAG, "提交生图: ckpt=${p.checkpointVersionId} ${p.width}x${p.height} " +
                    "steps=${p.steps} cfg=${p.cfgScale} seed=${p.seed} count=${p.imgCount} loras=${p.loras.size}")
                val resp = withContext(Dispatchers.IO) { LiblibApi.submitGenerate(payload) }
                _state.update {
                    it.copy(
                        submitting = false,
                        lastSubmitResp = com.liblib.webui.data.ApiClient.truncate(resp.toString(), 800)
                    )
                }
                var genId = LiblibApi.extractGenerateId(resp)
                if (genId == null) {
                    LogStore.w(TAG, "提交响应未含 generateId，用任务列表 diff 查找新任务 (before=${beforeIds.size})")
                    delay(1500)
                    val tasks = withContext(Dispatchers.IO) { LiblibApi.taskList(1, 10) }
                    genId = tasks.firstOrNull { it.generateId !in beforeIds }?.generateId
                    if (genId == null) {
                        // 兜底：列表里可能只显示最近任务，取第一个不在 before 里的；再不行取第一条
                        genId = tasks.firstOrNull()?.generateId?.takeIf { it !in beforeIds }
                    }
                }
                if (genId == null) {
                    _state.update { it.copy(lastError = "提交成功但未取到任务ID，请查看日志") }
                } else {
                    LogStore.i(TAG, "任务已创建 generateId=$genId")
                    watchTask(genId)
                }
                // 提交会消耗积分，刷新余额（失败不影响任务本身）
                loadAccount()
            } catch (t: Exception) {
                LogStore.e(TAG, "提交失败", t)
                _state.update { it.copy(submitting = false, lastError = "提交失败: ${t.message}") }
            }
        }
    }

    /** 恢复对进行中任务的跟踪（app 重启/切走回来不丢任务） */
    fun resumeRunningTask() {
        if (!session.isLoggedIn) return
        viewModelScope.launch {
            try {
                val tasks = withContext(Dispatchers.IO) { LiblibApi.taskList(1, 10) }
                val active = tasks.firstOrNull { it.isActive }
                if (active != null) {
                    LogStore.i(TAG, "发现进行中任务 ${active.generateId} (${active.percent}%)，恢复跟踪")
                    _state.update { it.copy(runningTask = active) }
                    watchTask(active.generateId)
                } else {
                    val done = tasks.firstOrNull { it.isDone }
                    if (done != null && _state.value.resultImages.isEmpty()) {
                        _state.update { it.copy(resultImages = done.imageUrls) }
                        LogStore.d(TAG, "展示最近完成任务图片: ${done.generateId}")
                    }
                }
            } catch (t: Exception) {
                LogStore.w(TAG, "恢复任务跟踪失败: ${t.message}")
            }
        }
    }

    fun watchTask(generateId: String) {
        pollJob?.cancel()
        trackedGenerateId = generateId
        pollJob = viewModelScope.launch {
            LogStore.i(TAG, "开始轮询任务进度: $generateId (3s/次)")
            var failCount = 0
            while (trackedGenerateId == generateId && isActive) {
                try {
                    val task = withContext(Dispatchers.IO) { LiblibApi.taskProgress(generateId) }
                    failCount = 0
                    _state.update {
                        it.copy(
                            runningTask = task,
                            resultImages = task.imageUrls.ifEmpty { it.resultImages },
                            lastError = if (task.errMsg.isNotBlank()) task.errMsg else it.lastError
                        )
                    }
                    if (task.imageUrls.isNotEmpty()) {
                        LogStore.i(TAG, "任务完成 generateId=$generateId 图片数=${task.imageUrls.size}")
                        _state.update { it.copy(runningTask = null) }
                        break
                    }
                    if (task.subStatus >= 2 && task.percent >= 100 && task.imageUrls.isEmpty()) {
                        // subStatus>=2 且无图：可能失败或保存中，再拉一次列表确认
                        val list = withContext(Dispatchers.IO) { LiblibApi.taskList(1, 10) }
                        val found = list.firstOrNull { it.generateId == generateId }
                        if (found == null || found.imageUrls.isNotEmpty() || found.subStatus >= 2) {
                            if (found == null || found.imageUrls.isEmpty()) {
                                LogStore.w(TAG, "任务结束但无图片: $generateId err='${found?.errMsg}'")
                                _state.update {
                                    it.copy(
                                        runningTask = null,
                                        lastError = found?.errMsg?.ifBlank { "任务已结束但没有返回图片" }
                                            ?: "任务已失效"
                                    )
                                }
                                break
                            }
                        }
                    }
                } catch (e: ApiException) {
                    if (e.code == 401 || e.code == 1100000101) {
                        LogStore.e(TAG, "轮询中登录失效")
                        _state.update {
                            it.copy(runningTask = null, lastError = "登录失效，请重新登录", loggedIn = false)
                        }
                        break
                    }
                    failCount++
                    LogStore.w(TAG, "轮询业务错误($failCount): ${e.message}")
                    if (failCount >= 10) {
                        _state.update { it.copy(runningTask = null, lastError = "进度查询失败: ${e.message}") }
                        break
                    }
                } catch (t: Exception) {
                    failCount++
                    LogStore.w(TAG, "轮询网络错误($failCount): ${t.message}")
                    if (failCount >= 10) {
                        _state.update { it.copy(runningTask = null, lastError = "进度查询网络失败: ${t.message}") }
                        break
                    }
                }
                delay(3000)
            }
            LogStore.i(TAG, "轮询结束: $generateId")
        }
    }

    fun cancelTask() {
        val id = _state.value.runningTask?.generateId ?: trackedGenerateId ?: return
        viewModelScope.launch {
            try {
                LogStore.i(TAG, "请求取消任务 $id")
                withContext(Dispatchers.IO) { LiblibApi.cancelTask(id) }
                delay(800)
                pollJob?.cancel()
                trackedGenerateId = null
                _state.update { it.copy(runningTask = null, info = "任务已取消") }
                LogStore.i(TAG, "任务取消成功 $id")
            } catch (t: Exception) {
                LogStore.e(TAG, "取消任务失败", t)
                _state.update { it.copy(lastError = "取消失败: ${t.message}") }
            }
        }
    }

    // ---------- 图库（历史参数加载） ----------

    fun loadGallery(reset: Boolean = true) {
        if (!session.isLoggedIn) {
            _state.update { it.copy(lastError = "请先登录") }
            return
        }
        if (_state.value.galleryLoading) return
        val page = if (reset) 1 else _state.value.gallery.size / GALLERY_PAGE_SIZE + 1
        viewModelScope.launch {
            _state.update { it.copy(galleryLoading = true) }
            try {
                val (list, hasMore) = withContext(Dispatchers.IO) {
                    LiblibApi.imageHistory(page, GALLERY_PAGE_SIZE)
                }
                _state.update { s ->
                    s.copy(
                        gallery = if (reset) list else s.gallery + list,
                        galleryHasMore = hasMore,
                        galleryLoading = false
                    )
                }
                LogStore.i(TAG, "图库加载 page=$page -> ${list.size} 张 (累计 ${if (reset) list.size else _state.value.gallery.size})")
            } catch (t: Exception) {
                LogStore.e(TAG, "图库加载失败", t)
                _state.update {
                    it.copy(galleryLoading = false, lastError = "图库加载失败: ${t.message}")
                }
            }
        }
    }

    fun deleteGalleryItem(item: GalleryItem) {
        if (!session.isLoggedIn) {
            _state.update { it.copy(lastError = "请先登录") }
            return
        }
        if (_state.value.deletingId != null) return
        viewModelScope.launch {
            _state.update { it.copy(deletingId = item.id) }
            try {
                withContext(Dispatchers.IO) { LiblibApi.deleteImage(item) }
                _state.update {
                    it.copy(
                        gallery = it.gallery.filter { g -> g.id != item.id },
                        deletingId = null,
                        info = "已删除 ${item.createTime}"
                    )
                }
                LogStore.i(TAG, "图库删除成功: id=${item.id} outputId=${item.outputId} taskParamLen=${item.taskParam.length}")
            } catch (t: Exception) {
                LogStore.e(TAG, "图库删除异常", t)
                _state.update {
                    it.copy(deletingId = null, lastError = "删除失败: ${t.message}")
                }
                // 异常时也确保重置 deletingId，防止卡死
                _state.update { it.copy(deletingId = null) }
            }
        }
    }

    // ---------- 图库：预览大图勾选打包下载 ----------

    /** 切换某张图的勾选状态（多选下载用） */
    fun toggleGallerySelection(id: String) {
        _state.update { s ->
            val next = if (id in s.selectedGalleryIds) s.selectedGalleryIds - id else s.selectedGalleryIds + id
            s.copy(selectedGalleryIds = next)
        }
    }

    /** 全选 / 清空当前已加载的图库 */
    fun toggleSelectAllGallery() {
        _state.update { s ->
            val all = s.gallery.map { it.id }.toSet()
            s.copy(selectedGalleryIds = if (s.selectedGalleryIds.size == all.size) emptySet() else all)
        }
    }

    fun clearGallerySelection() = _state.update { it.copy(selectedGalleryIds = emptySet()) }

    /**
     * 把当前勾选的图库图片下载为预览大图并打包成 zip，直接存入系统「下载」目录。
     * 存不进去（Android 9 及以下 / MediaStore 异常）时保留 zip 放进 state，供 UI 走系统分享兜底。
     */
    fun downloadSelectedPreviews() {
        val items = _state.value.gallery.filter { it.id in _state.value.selectedGalleryIds }
        if (items.isEmpty()) {
            _state.update { it.copy(lastError = "请先勾选要下载的图片") }
            return
        }
        if (_state.value.packageProgress != null) return
        viewModelScope.launch {
            _state.update { it.copy(packageProgress = 0 to items.size, lastError = null, info = null) }
            try {
                val result = GalleryDownloader.packagePreviews(items) { done, total ->
                    _state.update { it.copy(packageProgress = done to total) }
                }
                if (result.success == 0) {
                    throw IllegalStateException("全部 ${result.failed} 张下载失败，请检查网络后重试")
                }
                // 直接落盘到系统下载目录（IO 线程）；失败不删 zip，仍可分享兜底
                val saved = withContext(Dispatchers.IO) {
                    GalleryDownloader.saveToDownloads(AppServices.appContext, result.file, result.file.name)
                }
                val failTip = if (result.failed > 0) "（${result.failed} 张失败）" else ""
                _state.update {
                    it.copy(
                        packageProgress = null,
                        packageResult = if (saved == null) result.file else null,
                        info = if (saved != null) {
                            "已打包 ${result.success} 张预览大图，存入「下载」目录$failTip"
                        } else {
                            "已打包 ${result.success} 张$failTip，请在弹出的分享面板中保存"
                        },
                        selectedGalleryIds = emptySet()
                    )
                }
                LogStore.i(TAG, "预览大图打包完成: success=${result.success} failed=${result.failed} 存下载目录=${saved != null}")
            } catch (t: Exception) {
                LogStore.e(TAG, "预览大图打包失败", t)
                _state.update {
                    it.copy(packageProgress = null, lastError = "打包失败: ${t.message}")
                }
            }
        }
    }

    /** UI 分享完 zip 后调用，避免重复触发 */
    fun consumePackageResult() = _state.update { it.copy(packageResult = null) }

    /** 把图库某张图的历史参数灌入表单并持久化 */
    fun loadParamsFromGallery(item: GalleryItem) {
        viewModelScope.launch {
            try {
                val p = withContext(Dispatchers.IO) { LiblibApi.paramsFromGallery(item) }
                if (p == null) {
                    _state.update { it.copy(lastError = "该图没有可用的参数信息") }
                    return@launch
                }
                _state.update {
                    it.copy(
                        params = p.copy(
                            // 底模名若为空，尝试从已加载列表匹配
                            checkpointName = p.checkpointName.ifBlank {
                                it.ckptList.firstOrNull { c -> c.modelVersionId == p.checkpointVersionId }
                                    ?.displayLabel ?: ""
                            }
                        ),
                        info = "已加载 ${item.createTime} 的历史参数（LoRA ${p.loras.size} 个）",
                        resultImages = listOfNotNull(item.imgUrl.ifBlank { null })
                    )
                }
                paramsStore.save(_state.value.params)
                LogStore.i(TAG, "图库参数已加载: ${item.createTime} genId=${item.generateId} loras=${p.loras.size}")
                // 图库 taskParam 中 LoRA 没有 cover 字段，异步补全预览图
                fillLoraCovers()
            } catch (t: Exception) {
                LogStore.e(TAG, "图库参数加载失败", t)
                _state.update { it.copy(lastError = "参数加载失败: ${t.message}") }
            }
        }
    }

    fun clearError() = _state.update { it.copy(lastError = null, info = null) }

    companion object {
        private const val TAG = "VM"
        private const val GALLERY_PAGE_SIZE = 18
    }
}
