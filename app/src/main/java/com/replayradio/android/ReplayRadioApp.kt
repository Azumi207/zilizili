package com.replayradio.android

import android.app.Application
import com.replayradio.android.data.local.AppPreferences
import com.replayradio.android.data.network.BiliClient

class ReplayRadioApp : Application() {
    lateinit var prefs: AppPreferences
        private set

    lateinit var biliClient: BiliClient
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = AppPreferences(this)
        biliClient = BiliClient(prefs)
    }
}
