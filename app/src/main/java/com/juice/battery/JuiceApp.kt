package com.juice.battery

import android.app.Application
import android.content.Context
import com.juice.battery.work.WorkScheduler

class JuiceApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.createChannels()
        WorkScheduler.ensurePeriodicWork(this)
    }
}

/** Shortcut to the app-wide [AppContainer] from any Context. */
val Context.juiceContainer: AppContainer
    get() = (applicationContext as JuiceApp).container
