package com.aroet.arousik

import android.app.Application
import com.google.android.gms.ads.MobileAds
import com.aroet.arousik.ui.components.InterstitialAdManager

class ArousikApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // Global Uncaught Exception Handler to prevent silent instant crashes on startup
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                throwable.printStackTrace()
            } catch (_: Exception) {}
            defaultHandler?.uncaughtException(thread, throwable)
        }

        // Initialize Google AdMob SDK safely
        try {
            MobileAds.initialize(this) { InterstitialAdManager.loadAd(this) }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
