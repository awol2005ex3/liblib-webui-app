package com.liblib.webui.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.liblib.webui.log.LogStore

/**
 * 登录会话存储：WebView 登录后捕获的 Cookie / token / webid。
 * 使用 EncryptedSharedPreferences 加密存储。
 */
class SessionStore(context: Context) {

    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "session_secure",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (t: Throwable) {
        LogStore.e("SessionStore", "加密存储初始化失败，回退普通存储", t)
        context.getSharedPreferences("session_fallback", Context.MODE_PRIVATE)
    }

    var cookie: String
        get() = prefs.getString(KEY_COOKIE, "") ?: ""
        private set(v) = prefs.edit().putString(KEY_COOKIE, v).apply()

    var token: String
        get() = prefs.getString(KEY_TOKEN, "") ?: ""
        private set(v) = prefs.edit().putString(KEY_TOKEN, v).apply()

    var webid: String
        get() = prefs.getString(KEY_WEBID, "") ?: ""
        private set(v) = prefs.edit().putString(KEY_WEBID, v).apply()

    var userId: String
        get() = prefs.getString(KEY_USER_ID, "") ?: ""
        set(v) = prefs.edit().putString(KEY_USER_ID, v).apply()

    val isLoggedIn: Boolean get() = token.isNotBlank() && cookie.isNotBlank()

    /**
     * @param cookieMap name -> value（已按域名合并去重）
     */
    fun save(cookieMap: Map<String, String>, webid: String?) {
        val cookieStr = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val tk = cookieMap["usertoken"]
            ?: cookieMap["liblibai_usertoken"]
            ?: cookieMap["token"]
            ?: ""
        this.cookie = cookieStr
        this.token = tk
        this.webid = webid ?: cookieMap["webid"] ?: this.webid
        LogStore.d(
            "SessionStore",
            "保存登录会话: cookies=[${cookieMap.keys.joinToString(",")}], " +
                "token=${redact(tk)}, webid=${redact(this.webid)}, cookieLen=${cookieStr.length}"
        )
    }

    fun clear() {
        prefs.edit().clear().apply()
        LogStore.w("SessionStore", "清除登录会话")
    }

    fun cookieHeader(): String = cookie

    companion object {
        private const val KEY_COOKIE = "cookie"
        private const val KEY_TOKEN = "token"
        private const val KEY_WEBID = "webid"
        private const val KEY_USER_ID = "userId"

        fun redact(v: String): String = when {
            v.length <= 8 -> "***"
            else -> v.take(6) + "***" + v.takeLast(4)
        }

        /** 从 CookieManager 多域名抓取的 cookie 字符串合并为 name->value */
        fun mergeCookies(vararg cookieStrings: String?): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            for (s in cookieStrings) {
                if (s.isNullOrBlank()) continue
                for (pair in s.split(";")) {
                    val idx = pair.indexOf('=')
                    if (idx <= 0) continue
                    val name = pair.substring(0, idx).trim()
                    val value = pair.substring(idx + 1).trim()
                    if (name.isNotEmpty()) map[name] = value
                }
            }
            return map
        }

        fun base64UrlDecode(s: String): String = try {
            String(
                Base64.decode(s.replace('-', '+').replace('_', '/'), Base64.URL_SAFE or Base64.NO_WRAP)
            )
        } catch (_: Exception) {
            ""
        }
    }
}
