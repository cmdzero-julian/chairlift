package app.lawnchair.chairlift

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ChairliftWidgetAudit {
    private const val PREFS = "chairlift_widget_audit"
    private const val KEY_LOG = "events"
    private const val MAX_LINES = 40

    @JvmStatic
    fun isPackageInstalled(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return runCatching {
            context.packageManager.getApplicationInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }

    @JvmStatic
    @Synchronized
    fun record(context: Context, event: String) {
        runCatching {
            val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
            val existing = sp.getString(KEY_LOG, "").orEmpty()
                .lines()
                .filter { it.isNotBlank() }
                .toMutableList()
            existing.add("[$ts] $event")
            while (existing.size > MAX_LINES) {
                existing.removeAt(0)
            }
            sp.edit().putString(KEY_LOG, existing.joinToString("\n")).apply()
        }
    }

    @JvmStatic
    fun getLog(context: Context): String {
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return sp.getString(KEY_LOG, "").orEmpty().ifBlank { "No widget events recorded yet." }
    }
}
