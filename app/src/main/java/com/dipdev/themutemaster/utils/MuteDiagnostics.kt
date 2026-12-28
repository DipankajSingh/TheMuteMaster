package com.dipdev.themutemaster.utils

import android.content.Context
import android.util.Log

/** Local-only bounded trace. Do not pass coordinates, addresses, or user-entered names. */
object MuteDiagnostics {
    private const val MAX_LINES = 80
    @Synchronized
    fun record(context: Context, event: String) {
        Log.d("MuteDiagnostics", event)
        val prefs = context.applicationContext.getSharedPreferences("mute_diagnostics", Context.MODE_PRIVATE)
        val entry = "${System.currentTimeMillis()} $event"
        val lines = (prefs.getString("events", "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList() +
                entry).takeLast(MAX_LINES)
        prefs.edit().putString("events", lines.joinToString("\n")).apply()
    }
}
