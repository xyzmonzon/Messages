package org.fossify.messages.helpers

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A tiny persistent ring log of DND-while-driving notification decisions. The logcat buffer on the
 * phone rolls over long before a drive ends, so field tests kept coming back without evidence — this
 * keeps the last [MAX_ENTRIES] decisions in SharedPreferences, dumpable over adb after the fact via
 * the debug receiver.
 */
object DndDecisionLog {
    private const val PREFS = "fossify_dnd_decisions"
    private const val KEY = "entries"
    private const val SEP = "\u0001"
    private const val MAX_ENTRIES = 50

    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun append(context: Context, line: String) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val entries = prefs.getString(KEY, "")!!.split(SEP).filter { it.isNotEmpty() }.toMutableList()
            entries.add("${timeFormat.format(Date())} $line")
            while (entries.size > MAX_ENTRIES) entries.removeAt(0)
            prefs.edit().putString(KEY, entries.joinToString(SEP)).apply()
        } catch (_: Exception) {
        }
    }

    fun dump(context: Context): List<String> = try {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "")!!.split(SEP).filter { it.isNotEmpty() }
    } catch (_: Exception) {
        emptyList()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
