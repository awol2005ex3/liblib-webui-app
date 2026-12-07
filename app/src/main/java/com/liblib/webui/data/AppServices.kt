package com.liblib.webui.data

import android.annotation.SuppressLint
import android.content.Context
import com.liblib.webui.log.LogStore

/** 全局服务入口（避免引入 DI 框架） */
object AppServices {

    @SuppressLint("StaticFieldLeak")
    lateinit var appContext: Context

    lateinit var session: SessionStore
        private set

    lateinit var params: ParamsStore
        private set

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        LogStore.init(appContext)
        session = SessionStore(appContext)
        params = ParamsStore(appContext)
        LogStore.i("App", "服务初始化完成, isLoggedIn=${session.isLoggedIn}")
    }
}
