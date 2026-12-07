package com.liblib.webui.data

import android.annotation.SuppressLint
import android.content.Context
import com.liblib.webui.log.LogStore
import coil.ImageLoader
import coil.request.ImageRequest
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** 全局服务入口（避免引入 DI 框架） */
object AppServices {

    @SuppressLint("StaticFieldLeak")
    lateinit var appContext: Context

    lateinit var session: SessionStore
        private set

    lateinit var params: ParamsStore
        private set

    lateinit var coverCache: ModelCoverCache
        private set

    lateinit var imageLoader: ImageLoader
        private set

    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        LogStore.init(appContext)
        session = SessionStore(appContext)
        params = ParamsStore(appContext)
        coverCache = ModelCoverCache(appContext)
        imageLoader = buildImageLoader()
        LogStore.i("App", "服务初始化完成, isLoggedIn=${session.isLoggedIn}")
    }

    /**
     * 图片加载器：CDN（liblibai-online / images-wm.liblib.cloud）可能有防盗链，
     * 统一带浏览器 UA + Referer；加载结果写日志方便导出排查。
     */
    private fun buildImageLoader(): ImageLoader {
        val http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", BROWSER_UA)
                        .header("Referer", "https://www.liblib.art/")
                        .header("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8")
                        .build()
                )
            }
            .build()

        return ImageLoader.Builder(appContext)
            .okHttpClient(http)
            .build()
    }

    /** 统一构造图片请求：加载成功/失败都写日志（导出日志即可排查图片问题） */
    fun imageRequest(data: Any): ImageRequest =
        ImageRequest.Builder(appContext)
            .data(data)
            .listener(
                // 只记失败（排障用）；成功不记，避免滚动图库时刷屏
                onError = { request, errorResult ->
                    val t = errorResult.throwable
                    LogStore.w(
                        "Coil",
                        "图片加载失败: ${request.data} | ${t.javaClass.simpleName}: ${t.message}"
                    )
                }
            )
            .build()
}
