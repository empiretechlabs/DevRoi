package com.ng.empiretechlabs.devroi

import android.app.Application

class DevRoiApp : Application() {
    lateinit var store: ConnectionStore
        private set
    lateinit var mongo: MongoSession
        private set

    override fun onCreate() {
        super.onCreate()
        store = ConnectionStore(this)
        mongo = MongoSession()
        SelfUpdate.schedule(this)
        SelfUpdate.load(this)
    }
}
