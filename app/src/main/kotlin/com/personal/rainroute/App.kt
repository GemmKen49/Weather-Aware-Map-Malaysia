package com.personal.rainroute

import android.app.Application
import com.personal.rainroute.data.MapMemory
import com.personal.rainroute.data.OfflineFiles
import com.personal.rainroute.data.PlacesStore
import com.personal.rainroute.data.RoutePlanner
import com.personal.rainroute.data.SettingsStore
import com.personal.rainroute.data.TrackStore
import com.personal.rainroute.data.WeatherRepository
import com.personal.rainroute.data.WidgetStyleStore

/** Small manual dependency container shared by the screens and the trip service. */
class App : Application() {
    val settings by lazy { SettingsStore(this) }
    val memory by lazy { MapMemory(this) }
    val widgetStyle by lazy { WidgetStyleStore(this) }
    val places by lazy { PlacesStore(this) }
    val offline by lazy { OfflineFiles(this) }
    val weather by lazy { WeatherRepository(this) }
    val tracks by lazy { TrackStore(this) }
    val planner by lazy { RoutePlanner(this, offline) }

    override fun onCreate() {
        super.onCreate()
        // Keeps the on-the-hour weather refresh going (it is lost if the system cleared the alarm).
        com.personal.rainroute.trip.HourlyRefresh.schedule(this)
    }
}
