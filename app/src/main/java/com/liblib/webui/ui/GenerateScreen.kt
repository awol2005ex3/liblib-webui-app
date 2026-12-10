package com.liblib.webui.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.liblib.webui.data.AppServices
import com.liblib.webui.data.GenerateParams
import com.liblib.webui.data.ModelItem
import com.liblib.webui.data.ossPreview
import com.liblib.webui.log.LogStore
import com.liblib.webui.vm.GenerateViewModel
import kotlin.math.roundToInt

private val WIDTH_PRESETS = listOf(512, 640, 768, 896, 1024, 1216, 1280, 1536)
private val HEIGHT_PRESETS = listOf(512, 640, 768, 896, 1024, 1216, 1280, 1536)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GenerateScreen(
    onOpenLogin: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenGallery: () -> Unit = {},
    vm: GenerateViewModel = viewModel()
) {
    val state by vm.state.collectAsState()
    var showCkptSheet by remember { mutableStateOf(false) }
    var showLoraSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.refreshLoginState() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Liblib 文生图", fontSize = 18.sp) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                actions = {
                    if (state.loggedIn) {
                        TextButton(onClick = { vm.onLogout() }) { Text("退出登录") }
                    } else {
                        TextButton(onClick = onOpenLogin) { Text("登录", fontWeight = FontWeight.Bold) }
                    }
                    IconButton(onClick = onOpenGallery) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = "图库")
                    }
                    IconButton(onClick = onOpenLogs) {
                        Icon(Icons.Default.List, contentDescription = "日志")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ---------- 错误 / 提示 ----------
            state.lastError?.let { err ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(err, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.clearError() }) {
                            Icon(Icons.Default.Close, contentDescription = "关闭")
                        }
                    }
                }
            }
            state.info?.let { info ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(info, modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.clearError() }) {
                            Icon(Icons.Default.Close, contentDescription = "关闭")
                        }
                    }
                }
            }

            // ---------- 登录状态 ----------
            if (!state.loggedIn) {
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("未登录", style = MaterialTheme.typography.titleMedium)
                        Text("先登录 liblib.art 才能提交生图任务（短信登录）", style = MaterialTheme.typography.bodyMedium)
                        Button(
                            onClick = onOpenLogin,
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) { Text("打开登录页", fontSize = 16.sp) }
                    }
                }
            }

            // ---------- 剩余可用积分 ----------
            if (state.loggedIn) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer
                    )
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("剩余可用积分", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer)
                            val acc = state.account
                            if (acc != null) {
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text("${acc.usablePower}", fontSize = 30.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer)
                                    Spacer(Modifier.width(4.dp))
                                    Text("点可用 · ${acc.accountLevelName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer)
                                }
                                Text(
                                    "总计 ${acc.totalPower} · 已用 ${acc.usedPower} " +
                                        "（免费 ${acc.freeUsablePower} / 充值 ${acc.rechargeUsablePower}）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            } else {
                                Text(
                                    if (state.accountLoading) "加载中…" else "未获取到余额，点右侧刷新",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                        IconButton(onClick = { vm.loadAccount() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新积分")
                        }
                    }
                }
            }

            // ---------- 提示词 ----------
            SectionTitle("提示词 (Prompt)")
            OutlinedTextField(
                value = state.params.prompt,
                onValueChange = { s -> vm.updateParams { it.copy(prompt = s) }; vm.persistParams() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                placeholder = { Text("描述你想要的画面…") },
                minLines = 4
            )

            SectionTitle("反向提示词 (Negative)")
            OutlinedTextField(
                value = state.params.negativePrompt,
                onValueChange = { s -> vm.updateParams { it.copy(negativePrompt = s) }; vm.persistParams() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                placeholder = { Text("不希望出现的内容…（可留空）") },
                minLines = 2
            )

            // ---------- 底模 ----------
            SectionTitle("底模 (Checkpoint)")
            OutlinedButton(
                onClick = { showCkptSheet = true },
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) {
                Text(
                    state.params.checkpointName.ifBlank {
                        if (state.ckptList.isEmpty()) "加载中或点击选择底模" else "点击选择底模"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (state.loadingModels) {
                    Spacer(Modifier.width(8.dp))
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }

            // ---------- LoRA（全部平铺展示，解决6个LoRA显示不全的痛点） ----------
            SectionTitle("LoRA（已选 ${state.params.loras.size} 个，全部展示）")
            Card {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.params.loras.isEmpty()) {
                        Text("尚未添加 LoRA", color = MaterialTheme.colorScheme.outline)
                    }
                    state.params.loras.forEachIndexed { index, lora ->
                        LoraRow(
                            index = index,
                            name = lora.modelName,
                            version = lora.modelVersionName,
                            cover = lora.cover,
                            weight = lora.weight,
                            onWeight = { w -> vm.updateLoraWeight(index, w); vm.persistParams() },
                            onRemove = { vm.removeLora(index) }
                        )
                        if (index < state.params.loras.lastIndex) HorizontalDivider()
                    }
                    OutlinedButton(
                        onClick = { showLoraSheet = true },
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("添加 LoRA")
                    }
                }
            }

            // ---------- 生成参数 ----------
            SectionTitle("生成参数")
            Card {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NumberDropdown(
                            label = "宽",
                            value = state.params.width,
                            options = WIDTH_PRESETS,
                            onSelect = { v -> vm.updateParams { it.copy(width = v) }; vm.persistParams() },
                            modifier = Modifier.weight(1f)
                        )
                        NumberDropdown(
                            label = "高",
                            value = state.params.height,
                            options = HEIGHT_PRESETS,
                            onSelect = { v -> vm.updateParams { it.copy(height = v) }; vm.persistParams() },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    StepRow(
                        label = "步数 Steps",
                        value = state.params.steps,
                        range = 1..100,
                        onChange = { v -> vm.updateParams { it.copy(steps = v) }; vm.persistParams() }
                    )
                    CfgRow(
                        value = state.params.cfgScale,
                        onChange = { v -> vm.updateParams { it.copy(cfgScale = v) }; vm.persistParams() }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        var seedText by remember(state.params.seed) {
                            mutableStateOf(state.params.seed.toString())
                        }
                        OutlinedTextField(
                            value = seedText,
                            onValueChange = { s ->
                                seedText = s
                                s.toLongOrNull()?.let { v ->
                                    vm.updateParams { it.copy(seed = v) }
                                    vm.persistParams()
                                }
                            },
                            label = { Text("种子 Seed (-1随机)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        NumberDropdown(
                            label = "张数",
                            value = state.params.imgCount,
                            options = listOf(1, 2, 3, 4),
                            onSelect = { v -> vm.updateParams { it.copy(imgCount = v) }; vm.persistParams() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

                // ---------- 高分辨率 HiRes Fix ----------
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("高清修复 HiResFix", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "低分底图放大重绘，输出约 ${(state.params.width * state.params.upscaleBy).toInt()}×${(state.params.height * state.params.upscaleBy).toInt()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.params.hiResFix,
                        onCheckedChange = { v ->
                            vm.updateParams { it.copy(hiResFix = v) }
                            vm.persistParams()
                        }
                    )
                }
                if (state.params.hiResFix) {
                    StepRow(
                        "高清步数", state.params.hiresSteps, 1..100,
                        onChange = { v -> vm.updateParams { it.copy(hiresSteps = v) }; vm.persistParams() }
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("重绘幅度", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = state.params.denoisingStrength.toFloat(),
                            onValueChange = { v ->
                                vm.updateParams { it.copy(denoisingStrength = v.toDouble()) }
                            },
                            onValueChangeFinished = { vm.persistParams() },
                            valueRange = 0.1f..1f,
                            steps = 17,
                            modifier = Modifier.weight(2f)
                        )
                        Text(
                            String.format(java.util.Locale.CHINA, "%.2f", state.params.denoisingStrength),
                            Modifier.width(52.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("放大倍率", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(2f)
                        ) {
                            listOf(1.5, 2.0, 3.0).forEach { f ->
                                val selected =
                                    (state.params.upscaleBy * 10).toInt() == (f * 10).toInt()
                                OutlinedButton(
                                    onClick = {
                                        vm.updateParams { it.copy(upscaleBy = f) }
                                        vm.persistParams()
                                    },
                                    modifier = Modifier.weight(1f).height(44.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                    ),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                                        else Color.Transparent
                                    )
                                ) {
                                    Text("${f}x", fontSize = 14.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }

            // ---------- 生成按钮 ----------
            Button(
                onClick = { vm.submit() },
                enabled = !state.submitting && state.loggedIn,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (state.submitting) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(10.dp))
                    Text("提交中…", fontSize = 16.sp)
                } else {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Text("  生成图片", fontSize = 16.sp)
                }
            }
            if (state.lastSubmitResp != null && state.runningTask == null && state.resultImages.isEmpty()) {
                Text(
                    "上次提交响应: ${state.lastSubmitResp}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            // ---------- 任务进度 ----------
            val task = state.runningTask
            if (task != null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("任务 ${task.generateId}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text("${task.percent}%")
                        }
                        LinearProgressIndicator(
                            progress = { task.percent / 100f },
                            modifier = Modifier.fillMaxWidth().height(10.dp)
                        )
                        Text(
                            buildString {
                                append("阶段: ${task.subTypeName.ifBlank { "生成中" }}")
                                if (task.currentSteps > 0) append("  步数: ${task.currentSteps}/${task.totalStep}")
                                if (task.estTimeLeft > 0) append("  剩余约 ${task.estTimeLeft}s")
                                if (task.statusMsg.isNotBlank()) append("  ${task.statusMsg}")
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                        OutlinedButton(
                            onClick = { vm.cancelTask() },
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) { Text("取消任务", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }

            // ---------- 结果图 ----------
            if (state.resultImages.isNotEmpty()) {
                SectionTitle("生成结果 (${state.resultImages.size} 张)")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.resultImages.forEach { url ->
                        AsyncImage(
                            model = com.liblib.webui.data.AppServices.imageRequest(
                                com.liblib.webui.data.ossPreview(url)
                            ),
                            contentDescription = "生成结果",
                            imageLoader = com.liblib.webui.data.AppServices.imageLoader,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier
                                .size(160.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    // ---------- 底模选择弹层 ----------
    if (showCkptSheet) {
        ModelPickerSheet(
            title = "选择底模",
            items = state.ckptList,
            loading = state.loadingModels,
            onSearch = { vm.loadCheckpointList() },
            onSelect = { item ->
                vm.updateParams {
                    it.copy(checkpointVersionId = item.modelVersionId, checkpointName = item.displayLabel)
                }
                vm.persistParams()
                showCkptSheet = false
                LogStore.d("UI", "选择底模 ${item.displayLabel} (id=${item.modelVersionId})")
            },
            onDismiss = { showCkptSheet = false }
        )
    }

    // ---------- LoRA 选择弹层 ----------
    if (showLoraSheet) {
        // 打开面板时清空上一次搜索结果，列表只在输入关键词并搜索后出现
        LaunchedEffect(Unit) { vm.clearLoraSearchResults() }
        ModelPickerSheet(
            title = "添加 LoRA",
            items = state.loraSearchResults,
            loading = state.loadingModels,
            searchable = true,
            onSearch = { vm.searchLoras(it) },
            onSelect = { item ->
                vm.addLora(item)
                showLoraSheet = false
            },
            onDismiss = { showLoraSheet = false }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoraRow(
    index: Int,
    name: String,
    version: String,
    cover: String,
    weight: Float,
    onWeight: (Float) -> Unit,
    onRemove: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // LoRA 预览图（48dp，OSS 缩略 108px）
            AsyncImage(
                model = AppServices.imageRequest(ossPreview(cover, 108)),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                imageLoader = AppServices.imageLoader,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(6.dp))
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "#${index + 1}  $name",
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(version, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Close, contentDescription = "移除", tint = MaterialTheme.colorScheme.error)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("权重", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(40.dp))
            Slider(
                value = weight,
                onValueChange = onWeight,
                valueRange = 0f..1.5f,
                steps = 29,
                modifier = Modifier.weight(1f)
            )
            // 权重手动输入框：滑杆与输入双向同步
            var weightText by remember { mutableStateOf(String.format(java.util.Locale.US, "%.2f", weight)) }
            LaunchedEffect(weight) {
                // 滑杆拖动时刷新文本；用户输入合法值时两者相等，不覆盖正在输入的内容
                if (weightText.toFloatOrNull() != weight) {
                    weightText = String.format(java.util.Locale.US, "%.2f", weight)
                }
            }
            OutlinedTextField(
                value = weightText,
                onValueChange = { s ->
                    weightText = s
                    s.toFloatOrNull()?.let { v -> if (v in 0f..1.5f) onWeight(v) }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .width(72.dp)
                    .onFocusChanged { f ->
                        // 失焦时规范化文本（越界值回退到当前权重）
                        if (!f.isFocused) {
                            val v = weightText.toFloatOrNull()?.coerceIn(0f, 1.5f) ?: weight
                            weightText = String.format(java.util.Locale.US, "%.2f", v)
                            if (v != weight) onWeight(v)
                        }
                    }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NumberDropdown(
    label: String,
    value: Int,
    options: List<Int>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = value.toString(),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { opt ->
                DropdownMenuItem(
                    text = { Text("$opt") },
                    onClick = { onSelect(opt); expanded = false }
                )
            }
        }
    }
}

@Composable
private fun StepRow(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp)
            Text("$value", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun CfgRow(value: Double, onChange: (Double) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("CFG Scale", modifier = Modifier.weight(1f), fontSize = 14.sp)
            Text(
                String.format(java.util.Locale.US, "%.1f", value),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange((it * 2).roundToInt() / 2.0) },
            valueRange = 1f..30f,
            steps = 57,   // 0.5 步进
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPickerSheet(
    title: String,
    items: List<ModelItem>,
    loading: Boolean,
    onSearch: (String) -> Unit,
    onSelect: (ModelItem) -> Unit,
    onDismiss: () -> Unit,
    searchable: Boolean = false
) {
    var query by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf<String?>(null) }

    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(560.dp)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "关闭") }
            }
            if (searchable) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            query = it
                            if (it.isNotBlank()) hint = null
                        },
                        placeholder = { Text("搜索 LoRA 名称") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            // 不填搜索词不自动拉列表，提示先输入关键词
                            if (query.isBlank()) {
                                hint = "请输入关键词后再搜索"
                            } else {
                                hint = null
                                onSearch(query)
                            }
                        },
                        modifier = Modifier.height(56.dp)
                    ) { Text("搜索") }
                }
                hint?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onSearch(query) }, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Text(" 刷新")
                    }
                }
            }
            if (loading) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!loading && items.isEmpty()) {
                    Text(
                        if (searchable) "无结果，输入关键词搜索" else "列表为空，点击刷新",
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                items.forEach { item ->
                    androidx.compose.material3.Surface(
                        onClick = { onSelect(item) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 预览图（40dp，OSS 缩略 108px）
                            AsyncImage(
                                model = AppServices.imageRequest(ossPreview(item.cover, 108)),
                                contentDescription = item.modelName,
                                contentScale = ContentScale.Crop,
                                imageLoader = AppServices.imageLoader,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.modelName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.modelVersionName}  ·  id=${item.modelVersionId}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            if (item.defaultModel) Text("默认", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
