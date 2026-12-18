package com.empiretechlabs.mongopli

import android.app.Application

class MongopliApp : Application() {
    lateinit var store: ConnectionStore
        private set
    lateinit var mongo: MongoSession
        private set

    override fun onCreate() {
        super.onCreate()
        store = ConnectionStore(this)
        mongo = MongoSession()
    }
}
