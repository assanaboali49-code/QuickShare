package com.quickshare.app.util

import android.content.Context
import android.os.Build

class PrefsManager(context: Context) {
    private val prefs = context.getSharedPreferences("quickshare_prefs", Context.MODE_PRIVATE)

    var deviceName: String
        get() = prefs.getString("device_name", null)?.takeIf { it.isNotBlank() }
            ?: "${Build.MANUFACTURER} ${Build.MODEL}"
        set(value) = prefs.edit().putString("device_name", value.trim()).apply()

    var quickSave: Boolean
        get() = prefs.getBoolean("quick_save", false)
        set(value) = prefs.edit().putBoolean("quick_save", value).apply()

    var pinEnabled: Boolean
        get() = prefs.getBoolean("pin_enabled", false)
        set(value) = prefs.edit().putBoolean("pin_enabled", value).apply()

    var pinCode: String
        get() = prefs.getString("pin_code", "") ?: ""
        set(value) = prefs.edit().putString("pin_code", value.trim()).apply()
}
