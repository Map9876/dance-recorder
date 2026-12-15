package com.dancecam.recorder

import android.app.Application

class DanceCamApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashHandler.install(this)
    }
}
