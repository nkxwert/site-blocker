package io.github.siteblocker

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        BlocklistStore.init(this)
        Limits.init(this)
    }
}
