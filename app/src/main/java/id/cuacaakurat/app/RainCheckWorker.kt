package id.cuacaakurat.app

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/**
 * Runs on Android's WorkManager schedule (minimum periodic interval: 15 minutes).
 * Android may defer execution to protect battery; this is not a real-time guarantee.
 */
class RainCheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("weather", Context.MODE_PRIVATE)
        val lat = prefs.getString("lat", "-6.2088")?.toDoubleOrNull() ?: -6.2088
        val lon = prefs.getString("lon", "106.8456")?.toDoubleOrNull() ?: 106.8456
        val place = prefs.getString("place", "Jakarta") ?: "Jakarta"
        return try {
            val weather = WeatherApi.load(lat, lon, place)
            showRainNotification(applicationContext, weather)\n            showHeatNotification(applicationContext, weather)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
