package com.stonx.wasl

import android.app.Application
import android.content.Context
import android.util.Log
import com.stonx.wasl.call.Media
import com.stonx.wasl.data.Store
import computer.iroh.IrohAndroid
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    /** One failed task must not take the whole line down: friends could not ring until the app is opened again. */
    private val survive = CoroutineExceptionHandler { _, e -> Log.e("wasl", "task failed", e) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + survive)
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
