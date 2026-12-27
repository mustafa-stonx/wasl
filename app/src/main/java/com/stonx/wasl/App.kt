package com.stonx.wasl

import android.app.Application
import android.content.Context
import com.stonx.wasl.call.Media
import com.stonx.wasl.data.Store
import computer.iroh.IrohAndroid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var line: Line

    override fun onCreate() {
        super.onCreate()
        IrohAndroid.installAndroidContext(this)
        Media.prepare(this)
        line = Line(this, Store(this), scope)
        Notices.channels(this)
    }
}

val Context.line get() = (applicationContext as App).line
