package io.github.hermesgadget.zhop

import android.app.Application

class ZhopApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
