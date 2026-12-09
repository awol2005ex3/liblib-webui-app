package com.liblib.webui.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.liblib.webui.data.AppServices
import com.liblib.webui.data.GalleryItem
import com.liblib.webui.data.ossPreview
import com.liblib.webui.log.LogStore
import com.liblib.webui.vm.GenerateViewModel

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
    var selected by remember { mutableStateOf<GalleryItem?>(null) }

    LaunchedEffect(Unit) {
        if (state.gallery.isEmpty()) vm.loadGallery(reset = true)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("图库 · 点图片加载参数", fontSize = 18.sp) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadGallery(reset = true) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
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
                            GalleryCell(item = item, onClick = { selected = item })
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
}

@Composable
private fun GalleryCell(item: GalleryItem, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
    ) {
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
