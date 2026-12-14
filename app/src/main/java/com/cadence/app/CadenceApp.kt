package com.cadence.app

import android.app.Application

class CadenceApp : Application() {

    lateinit var container: CadenceContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = CadenceContainer(this)
        container.ensureEngineHydrated()
    }
}
