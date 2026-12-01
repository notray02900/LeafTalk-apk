package com.leaftalk.app

import android.app.Application
import com.leaftalk.app.core.di.LeafTalkContainer

class LeafTalkApp : Application() {
    lateinit var container: LeafTalkContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = LeafTalkContainer(this)
        container.callNotificationManager.ensureChannels()
    }
}
