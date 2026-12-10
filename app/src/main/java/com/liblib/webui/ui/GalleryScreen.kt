package com.liblib.webui.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.liblib.webui.data.AppServices
import com.liblib.webui.data.GalleryItem
import com.liblib.webui.data.ossPreview
import com.liblib.webui.log.LogStore
import com.liblib.webui.vm.GenerateViewModel
import java.io.File

/**
 * 图库：展示历史生成图片，点选后加载该图的完整历史参数（目标 6）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    onBack: () -> Unit,
    onParamsLoaded: () -> Unit,
    vm: GenerateViewModel = viewModel()
) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    var selected by remember { mutableStateOf<GalleryItem?>(null) }
    var deleting by remember { mutableStateOf<GalleryItem?>(null) }
    var selectMode by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (state.gallery.isEmpty()) vm.loadGallery(reset = true)
    }

    // 打包完成后调起系统分享（保存到网盘/微信/文件管理器等）
    state.packageResult?.let { zip ->
        LaunchedEffect(zip) {
            shareZip(context, zip)
            vm.consumePackageResult()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selectMode) "图库 · 已选 ${state.selectedGalleryIds.size} 张"
                        else "图库 · 点图片加载参数",
                        fontSize = 18.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadGallery(reset = true) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                    IconButton(onClick = {
                        selectMode = !selectMode
                        if (!selectMode) vm.clearGallerySelection()
                    }) {
                        Icon(
                            if (selectMode) Icons.Default.Close else Icons.Default.CheckCircle,
                            contentDescription = if (selectMode) "退出多选" else "多选下载"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.galleryLoading && state.gallery.isEmpty() -> {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                state.gallery.isEmpty() -> {
                    Column(
                        Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("暂无历史图片", color = MaterialTheme.colorScheme.outline)
                        OutlinedButton(onClick = { vm.loadGallery(reset = true) }) { Text("刷新") }
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(150.dp),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(state.gallery, key = { it.id }) { item ->
                            GalleryCell(
                                item = item,
                                isDeleting = state.deletingId == item.id,
                                selectMode = selectMode,
                                isSelected = item.id in state.selectedGalleryIds,
                                onClick = {
                                    if (selectMode) {
                                        vm.toggleGallerySelection(item.id)
                                    } else {
                                        selected = item
                                    }
                                },
                                onDelete = { deleting = item }
                            )
                        }
                        if (state.galleryHasMore) {
                            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                OutlinedButton(
                                    onClick = { vm.loadGallery(reset = false) },
                                    enabled = !state.galleryLoading,
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    if (state.galleryLoading) {
                                        CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text("加载更多")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 多选模式底部操作栏：全选 / 打包下载（主按钮 ≥52dp）
            if (selectMode) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.packageProgress?.let { (done, total) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("正在下载预览大图 $done/$total", fontSize = 13.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { vm.toggleSelectAllGallery() },
                            modifier = Modifier.height(52.dp)
                        ) {
                            Text(if (state.selectedGalleryIds.size == state.gallery.size) "取消全选" else "全选")
                        }
                        Spacer(Modifier.width(12.dp))
                        Button(
                            onClick = { vm.downloadSelectedPreviews() },
                            enabled = state.selectedGalleryIds.isNotEmpty() && state.packageProgress == null,
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (state.packageProgress != null) "打包中..."
                                else "打包下载 ${state.selectedGalleryIds.size} 张预览大图",
                                fontSize = 15.sp
                            )
                        }
                    }
                }
            }

            state.info?.takeIf { state.lastError == null }?.let { msg ->
                Card(
                    Modifier.align(Alignment.BottomCenter).padding(16.dp),
                    colors = androidx.compose.material3.CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(msg, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        IconButton(onClick = { vm.clearError() }) {
                            Icon(Icons.Default.Close, contentDescription = "关闭")
                        }
                    }
                }
            }

            state.lastError?.let { err ->
                Card(
                    Modifier.align(Alignment.BottomCenter).padding(16.dp),
                    colors = androidx.compose.material3.CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(err, color = MaterialTheme.colorScheme.onErrorContainer)
                        IconButton(onClick = { vm.clearError() }) {
                            Icon(Icons.Default.Close, contentDescription = "关闭")
                        }
                    }
                }
            }
        }
    }

    // ---------- 选中图片：加载参数确认 ----------
    selected?.let { item ->
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { selected = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("历史图片", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    val index = state.gallery.indexOfFirst { it.id == item.id }
                    IconButton(
                        onClick = { state.gallery.getOrNull(index - 1)?.let { selected = it } },
                        enabled = index > 0
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "上一张")
                    }
                    IconButton(
                        onClick = { state.gallery.getOrNull(index + 1)?.let { selected = it } },
                        enabled = index >= 0 && index < state.gallery.lastIndex
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "下一张")
                    }
                    Text("${index + 1}/${state.gallery.size}", fontSize = 12.sp)
                    IconButton(onClick = { selected = null }) {
                        Icon(Icons.Default.Close, contentDescription = "关闭")
                    }
                }
                GalleryImage(
                    item = item,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
                Text(
                    "时间: ${item.createTime}\n尺寸: ${item.width}x${item.height}  任务: ${item.generateId}\n" +
                        if (item.hasParams) "包含完整参数（提示词/底模/LoRA/步数等）" else "该图没有参数信息",
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(
                    onClick = {
                        vm.loadParamsFromGallery(item)
                        selected = null
                        onParamsLoaded()
                    },
                    enabled = item.hasParams,
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("加载该图历史参数", fontSize = 15.sp) }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // ---------- 删除确认对话框 ----------
    deleting?.let { item ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除确认") },
            text = { Text("确定要删除 ${item.createTime} 的图片吗？") },
            confirmButton = {
                Button(onClick = { 
                    selected = null   // 清除已选中项，防止底部弹窗引用已删除图片
                    deleting = null; 
                    vm.deleteGalleryItem(item) 
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun GalleryCell(
    item: GalleryItem,
    isDeleting: Boolean = false,
    selectMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                else Modifier
            )
            .clickable(onClick = onClick)
    ) {
        Column {
            GalleryImage(
                item = item,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(150.dp)
            )
            Text(
                item.createTime,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
        if (selectMode) {
            // 多选模式：左上角勾选框（触控区 ≥48dp）
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(48.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            )
        } else if (!isDeleting) {
            // 右上角删除按钮
            OutlinedButton(
                onClick = onDelete,
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                Icon(Icons.Default.Delete, contentDescription = "删除图片", modifier = Modifier.size(24.dp))
            }
        }
    }
}

/** 把打包好的 zip 通过系统分享面板交出去（可保存到网盘/微信/文件管理器） */
private fun shareZip(context: Context, zip: File) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zip)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "liblib 预览大图 ${zip.nameWithoutExtension}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "保存预览大图压缩包"))
        LogStore.i("Gallery", "已调起 zip 分享: ${zip.name} ${zip.length() / 1024}KB")
    } catch (e: Exception) {
        LogStore.e("Gallery", "zip 分享失败", e)
    }
}

/**
 * 图库图片：三级回退 —— 原图预览(640 webp) → 水印图预览(640) → 全尺寸原图。
 * 页面同款 OSS 缩放参数（几百KB），避免直接下 2.7~7.7MB 原图被网络中断。
 * 失败由 AppServices.imageLoader 的 Listener 写入日志。
 */
@Composable
private fun GalleryImage(item: GalleryItem, contentScale: ContentScale, modifier: Modifier = Modifier) {
    val candidates = remember(item.id) {
        listOfNotNull(
            ossPreview(item.imgUrl).ifBlank { null },
            ossPreview(item.wmUrl).ifBlank { null },
            item.imgUrl.ifBlank { null }
        ).distinct()
    }
    var idx by remember(item.id) { mutableStateOf(0) }
    val url = candidates.getOrElse(idx) { candidates.firstOrNull() ?: "" }
    AsyncImage(
        model = AppServices.imageRequest(url),
        contentDescription = item.createTime,
        imageLoader = AppServices.imageLoader,
        contentScale = contentScale,
        onError = {
            if (idx < candidates.lastIndex) {
                LogStore.w("Coil", "图片加载失败(${idx + 1}/${candidates.size})，回退下一级: ${candidates[idx + 1]}")
                idx++
            }
        },
        modifier = modifier
    )
}
