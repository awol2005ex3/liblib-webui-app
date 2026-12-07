package com.liblib.webui.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.liblib.webui.data.AppServices
import com.liblib.webui.log.LogStore
import kotlinx.coroutines.delay

/**
 * 弹出式 WebView 登录页：打开 https://www.liblib.art，用户完成短信登录后
 * 自动捕获 Cookie(usertoken/webid 等) 返回给调用方。
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var checking by remember { mutableStateOf(false) }

    val cookieManager = remember { CookieManager.getInstance() }

    // 轮询 Cookie，检测登录成功
    LaunchedEffect(Unit) {
        cookieManager.setAcceptCookie(true)
        LogStore.i("Login", "打开登录页 https://www.liblib.art")
        while (true) {
            delay(1200)
            try {
                val cWww = cookieManager.getCookie("https://www.liblib.art")
                val cBridge = cookieManager.getCookie("https://bridge.liblib.art")
                val cApi = cookieManager.getCookie("https://api2.liblib.art")
                val merged = com.liblib.webui.data.SessionStore.mergeCookies(cWww, cBridge, cApi)
                val hasToken = merged.containsKey("usertoken") ||
                    merged.containsKey("liblibai_usertoken") ||
                    merged.containsKey("token")
                if (hasToken && !checking) {
                    checking = true
                    LogStore.i("Login", "检测到登录 Cookie: [${merged.keys.joinToString(",")}]")
                    val webid = merged["webid"]
                    AppServices.session.save(merged, webid)
                    LogStore.i("Login", "登录成功，会话已保存")
                    onLoggedIn()
                    break
                }
            } catch (t: Exception) {
                LogStore.e("Login", "Cookie 检测异常", t)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("登录 LiblibAI") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        // 使用桌面 UA，保证登录页与 PC 站点行为一致
                        settings.userAgentString =
                            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                loading = false
                                LogStore.d("Login", "页面加载完成: $url")
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean = false // 全部在应用内打开
                        }
                        LogStore.d("Login", "加载 https://www.liblib.art")
                        loadUrl("https://www.liblib.art")
                    }
                }
            )
            if (loading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                )
            }
        }
    }
}
