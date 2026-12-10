package com.liblib.webui.data

import com.liblib.webui.log.LogStore
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : Exception(message)

/**
 * liblib HTTP 客户端。
 *
 * 站点约定（从 web 页面源码分析得出）:
 *  - gateway 路径走 https://bridge.liblib.art，api 路径走 https://api2.liblib.art
 *  - 请求头必须带 token（登录 cookie usertoken 的值）与 webid
 *  - Cookie 头带上全部 .liblib.art cookie
 *  - 每个请求 query 追加 timestamp=毫秒（站点 axios 拦截器行为）
 *  - 响应统一为 {code, msg, data}，code==0 成功，401/1100000101 登录失效
 */
object ApiClient {

    const val BRIDGE_HOST = "https://bridge.liblib.art"
    const val API_HOST = "https://api2.liblib.art"
    private const val TAG = "Api"

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** 把 gateway 或 api 路径拼成完整 URL */
    fun resolveUrl(path: String): String = when {
        path.startsWith("http") -> path
        path.startsWith("/gateway/") -> BRIDGE_HOST + path
        path.startsWith("/api/") -> API_HOST + path
        else -> BRIDGE_HOST + path
    }

    /**
     * POST JSON，返回解析后的整个响应对象 {code,msg,data}。
     * code != 0 时抛 [ApiException]。
     */
    fun postJson(path: String, body: JSONObject, session: SessionStore): JSONObject {
        val url = resolveUrl(path) + "?timestamp=${System.currentTimeMillis()}"
        val bodyStr = body.toString()

        val reqBuilder = Request.Builder()
            .url(url)
            .post(bodyStr.toRequestBody(jsonType))
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", "application/json, text/plain, */*")
            .header("Origin", "https://www.liblib.art")
            .header("Referer", "https://www.liblib.art/")

        if (session.token.isNotBlank()) reqBuilder.header("token", session.token)
        if (session.webid.isNotBlank()) reqBuilder.header("webid", session.webid)
        if (session.cookie.isNotBlank()) reqBuilder.header("Cookie", session.cookie)

        LogStore.d(TAG, ">>> POST $path")
        LogStore.d(TAG, "    body=${truncate(bodyStr, 1500)}")

        val request = reqBuilder.build()
        val response = try {
            client.newCall(request).execute()
        } catch (io: IOException) {
            LogStore.e(TAG, "!!! 网络异常 POST $path: ${io.message}", io)
            throw IOException("网络异常: ${io.message}")
        }

        response.use { resp ->
            val respBody = resp.body?.string() ?: ""
            LogStore.d(TAG, "<<< POST $path http=${resp.code} len=${respBody.length}")
            LogStore.d(TAG, "    resp=${truncate(respBody, 3000)}")

            if (!resp.isSuccessful && resp.code == 401) {
                throw ApiException(401, "登录失效(http401)，请重新登录")
            }
            if (respBody.isBlank()) {
                throw ApiException(resp.code, "响应为空 (http ${resp.code})")
            }
            val json = try {
                JSONObject(respBody)
            } catch (e: Exception) {
                LogStore.e(TAG, "响应非 JSON: ${truncate(respBody, 500)}", e)
                throw ApiException(resp.code, "响应解析失败: ${truncate(respBody, 200)}")
            }
            val code = json.optInt("code", 0)
            if (code == 401 || code == 1100000101) {
                throw ApiException(code, json.optString("msg", "登录失效，请重新登录"))
            }
            if (code != 0) {
                val msg = json.optString("msg", "未知错误")
                LogStore.w(TAG, "业务错误 code=$code msg=$msg path=$path")
                throw ApiException(code, msg)
            }
            return json
        }
    }

    /**
     * GET JSON，返回解析后的整个响应对象 {code,msg,data}。
     * 与 postJson 共用站点请求头/日志/包络错误处理，仅方法与 body 不同。
     * path 可自带 query（如 /api/www/member/account?isApp=false），timestamp 用 & 追加。
     */
    fun getJson(path: String, session: SessionStore): JSONObject {
        val sep = if (path.contains("?")) "&" else "?"
        val url = resolveUrl(path) + sep + "timestamp=${System.currentTimeMillis()}"

        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json, text/plain, */*")
            .header("Origin", "https://www.liblib.art")
            .header("Referer", "https://www.liblib.art/")

        if (session.token.isNotBlank()) reqBuilder.header("token", session.token)
        if (session.webid.isNotBlank()) reqBuilder.header("webid", session.webid)
        if (session.cookie.isNotBlank()) reqBuilder.header("Cookie", session.cookie)

        LogStore.d(TAG, ">>> GET $path")

        val request = reqBuilder.build()
        val response = try {
            client.newCall(request).execute()
        } catch (io: IOException) {
            LogStore.e(TAG, "!!! 网络异常 GET $path: ${io.message}", io)
            throw IOException("网络异常: ${io.message}")
        }

        response.use { resp ->
            val respBody = resp.body?.string() ?: ""
            LogStore.d(TAG, "<<< GET $path http=${resp.code} len=${respBody.length}")
            LogStore.d(TAG, "    resp=${truncate(respBody, 3000)}")

            if (resp.code == 401) {
                throw ApiException(401, "登录失效(http401)，请重新登录")
            }
            if (respBody.isBlank()) {
                throw ApiException(resp.code, "响应为空 (http ${resp.code})")
            }
            val json = try {
                JSONObject(respBody)
            } catch (e: Exception) {
                LogStore.e(TAG, "响应非 JSON: ${truncate(respBody, 500)}", e)
                throw ApiException(resp.code, "响应解析失败: ${truncate(respBody, 200)}")
            }
            val code = json.optInt("code", 0)
            if (code == 401 || code == 1100000101) {
                throw ApiException(code, json.optString("msg", "登录失效，请重新登录"))
            }
            if (code != 0) {
                val msg = json.optString("msg", "未知错误")
                LogStore.w(TAG, "业务错误 code=$code msg=$msg path=$path")
                throw ApiException(code, msg)
            }
            return json
        }
    }

    fun truncate(s: String, max: Int): String =
        if (s.length <= max) s else s.substring(0, max) + "...[+${s.length - max}chars]"
}
