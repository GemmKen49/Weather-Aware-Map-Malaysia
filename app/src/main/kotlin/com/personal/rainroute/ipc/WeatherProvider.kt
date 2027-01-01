package com.personal.rainroute.ipc

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.personal.rainroute.App
import com.personal.rainroute.core.WidgetPayload
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lets my home screen app read the weather without its own network code or an Android widget.
 *
 * `call("get")` returns the saved forecast as JSON under [KEY_JSON] with no network use.
 * `call("refresh")` fetches first (up to ~10 s) and then returns the same, falling back to the saved copy.
 * Readers watch [uri] with a ContentObserver and are told whenever a newer forecast is saved.
 *
 * The provider is exported without a permission, because the two apps are signed with different keys.
 * Any app on the phone can read the forecast and the area name. Fine for a personal phone.
 */
class WeatherProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        val app = ctx.applicationContext as App
        val out = Bundle()
        when (method) {
            METHOD_GET, METHOD_REFRESH -> {
                if (method == METHOD_REFRESH) {
                    // Binder threads may block, but not forever.
                    runCatching {
                        runBlocking {
                            withTimeoutOrNull(10_000) {
                                runCatching { app.weather.warnings() }
                                app.weather.local(app.memory.weatherPoint(), force = false, label = app.memory.weatherSpot()?.name)
                            }
                        }
                    }
                }
                val saved = app.weather.savedLocal()
                if (saved == null) {
                    out.putBoolean(KEY_EMPTY, true)
                } else {
                    val states = app.settings.load().states
                    val warning = app.weather.savedWarnings().firstOrNull { w -> w.states.any { it in states } }?.title
                    out.putString(KEY_JSON, WidgetPayload.build(saved.value.area, saved.fetchedAt, saved.stale, saved.value.overview, warning))
                }
                out.putInt(KEY_VERSION, WidgetPayload.VERSION)
            }
            else -> return null
        }
        return out
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        /** The authority follows the app's id (declared as `${applicationId}.weather` in the manifest). */
        fun authority(context: Context) = context.packageName + ".weather"
        fun uri(context: Context): Uri = Uri.parse("content://" + authority(context))
        const val METHOD_GET = "get"
        const val METHOD_REFRESH = "refresh"
        const val KEY_JSON = "json"
        const val KEY_EMPTY = "empty"
        const val KEY_VERSION = "version"

        /** Tells watching apps that a newer forecast has been saved. */
        fun notifyChanged(context: Context) {
            runCatching { context.contentResolver.notifyChange(uri(context), null) }
        }
    }
}
