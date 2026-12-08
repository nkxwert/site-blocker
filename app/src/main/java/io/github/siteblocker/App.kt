package io.github.siteblocker

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        BlocklistStore.init(this)
        History.init(this) // before Limits, which records into it as it settles
        Limits.init(this)
        QuoteStore.init(this)
    }
}
