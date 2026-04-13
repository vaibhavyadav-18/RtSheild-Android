package com.example.scamdetector

import android.app.Application
import android.util.Log
import com.example.scamdetector.data.db.AppDatabase
import com.example.scamdetector.data.prefs.AppPreferences

/**
 * Application class for RtShield.
 * Initializes singletons: Room DB, SharedPreferences wrapper, global crash handler.
 */
class RtShieldApp : Application() {

    lateinit var database: AppDatabase
        private set

    lateinit var preferences: AppPreferences
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this

        // Global crash handler
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e(TAG, "Uncaught exception in thread ${thread.name}", throwable)
            defaultHandler?.uncaughtException(thread, throwable)
        }

        database = AppDatabase.getInstance(this)
        preferences = AppPreferences(this)

        Log.d(TAG, "RtShieldApp initialized")
    }

    companion object {
        private const val TAG = "RtShieldApp"

        @Volatile
        private lateinit var instance: RtShieldApp

        fun getInstance(): RtShieldApp = instance
    }
}
