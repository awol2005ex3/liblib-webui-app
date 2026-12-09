package com.liblib.webui.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.liblib.webui.log.LogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 图库「预览大图」批量下载。
 *
 * 背景：站点下载原图走 /api/www/img/getDownloadUrl，无水印高清图需要会员；
 * 但图库条目里的 originalImageId 裸链 + OSS 缩放参数（w_2048 + webp）可公开下载，
 * 实测保持原始像素尺寸、体积仅原图几十分之一（chrome-devtools 实测 2026-12-09）。
 * 因此这里统一下载缩放大图，绕开会员限制，也避免大图下载中断。
 *
 * 每个候选 URL 逐个尝试（原图缩放 → 水印图缩放 → 原图裸链 → 水印图裸链），
 * 全部失败才记一张失败；单张失败不影响其余图片打包。
 */
object GalleryDownloader {

    private const val TAG = "Download"
    /** 预览大图宽度：页面点开预览同款逻辑，不放大只缩小，保持原始像素 */
    private const val PREVIEW_WIDTH = 2048
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    data class PackResult(
        val file: File,
        val success: Int,
        val failed: Int
    )

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * 把选中的图库图片下载为预览大图并打包成 zip（main-safe，全程 IO 线程）。
     * @param onProgress 每处理完一张回调 (已完成数, 总数)，用于 UI 进度显示
     */
    suspend fun packagePreviews(
        items: List<GalleryItem>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): PackResult = withContext(Dispatchers.IO) {
        val dir = File(AppServices.appContext.cacheDir, "downloads").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val zip = File(dir, "liblib_gallery_$stamp.zip")

        var success = 0
        var failed = 0
        ZipOutputStream(zip.outputStream()).use { zos ->
            items.forEachIndexed { index, item ->
                val bytes = downloadFirstSuccess(item)
                if (bytes == null) {
                    failed++
                    LogStore.w(TAG, "预览大图下载失败，跳过: ${item.createTime} outputId=${item.outputId}")
                } else {
                    val seq = String.format(Locale.getDefault(), "%02d", index + 1)
                    val ext = bytes.second
                    val name = "${seq}_${item.outputId.ifBlank { item.id }}$ext"
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(bytes.first)
                    zos.closeEntry()
                    success++
                    LogStore.i(TAG, "预览大图已打包: $name ${bytes.first.size / 1024}KB")
                }
                onProgress(index + 1, items.size)
            }
        }
        LogStore.i(TAG, "打包完成: 成功=$success 失败=$failed zip=${zip.name} 大小=${zip.length() / 1024}KB")
        PackResult(zip, success, failed)
    }

    /**
     * 把 zip 直接写进系统「下载」目录（MediaStore，Android 10+ 无需存储权限）。
     * 成功返回 content Uri；低版本 Android 或 MediaStore 异常返回 null，UI 走系统分享兜底。
     */
    fun saveToDownloads(context: Context, zip: File, displayName: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            LogStore.w(TAG, "Android 9 及以下不支持 MediaStore 下载目录，改用系统分享")
            return null
        }
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: run {
                    LogStore.w(TAG, "MediaStore 插入失败，改用系统分享")
                    return null
                }
            context.contentResolver.openOutputStream(uri)?.use { out ->
                zip.inputStream().use { it.copyTo(out) }
            } ?: run {
                LogStore.w(TAG, "MediaStore 打开输出流失败，清理记录并改用系统分享")
                context.contentResolver.delete(uri, null, null)
                return null
            }
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            context.contentResolver.update(uri, done, null, null)
            LogStore.i(TAG, "压缩包已保存到下载目录: $displayName uri=$uri size=${zip.length() / 1024}KB")
            uri
        } catch (t: Throwable) {
            LogStore.w(TAG, "保存到下载目录失败: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    /** 依次尝试候选 URL，返回第一个成功的 (字节, 扩展名)；全部失败返回 null */
    private fun downloadFirstSuccess(item: GalleryItem): Pair<ByteArray, String>? {
        for (url in candidates(item)) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", BROWSER_UA)
                    .header("Referer", "https://www.liblib.art/")
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body
                    LogStore.d(TAG, "GET 预览大图 http=${resp.code} type=${body?.contentType()} url=${truncate(url, 200)}")
                    if (!resp.isSuccessful || body == null) {
                        LogStore.w(TAG, "预览大图 HTTP ${resp.code}，尝试下一候选")
                        return@use
                    }
                    val data = body.bytes()
                    LogStore.d(TAG, "  下载完成 ${data.size / 1024}KB")
                    if (data.isEmpty()) {
                        LogStore.w(TAG, "预览大图响应为空，尝试下一候选")
                        return@use
                    }
                    return data to extensionOf(url)
                }
            } catch (e: Exception) {
                if (e is IOException) {
                    LogStore.w(TAG, "预览大图网络异常: ${e.message}，尝试下一候选")
                } else {
                    LogStore.e(TAG, "预览大图异常", e)
                }
            }
        }
        return null
    }

    /** 候选 URL：优先缩放大图（无会员限制），再退裸链 */
    private fun candidates(item: GalleryItem): List<String> = listOfNotNull(
        item.imgUrl.takeIf { it.isNotBlank() }?.let { ossPreview(it, PREVIEW_WIDTH) },
        item.wmUrl.takeIf { it.isNotBlank() }?.let { ossPreview(it, PREVIEW_WIDTH) },
        item.imgUrl.takeIf { it.isNotBlank() },
        item.wmUrl.takeIf { it.isNotBlank() }
    ).distinct()

    /** 按 URL 推断 zip 内文件扩展名，保证用户能直接打开 */
    private fun extensionOf(url: String): String {
        val path = url.substringBefore('?')
        return when {
            url.contains("format,webp") -> ".webp"
            path.endsWith(".png", ignoreCase = true) -> ".png"
            path.endsWith(".gif", ignoreCase = true) -> ".gif"
            path.endsWith(".jpeg", ignoreCase = true) || path.endsWith(".jpg", ignoreCase = true) -> ".jpg"
            else -> ".png"
        }
    }

    private fun truncate(s: String, max: Int) =
        if (s.length <= max) s else s.substring(0, max) + "...[+${s.length - max}chars]"
}
