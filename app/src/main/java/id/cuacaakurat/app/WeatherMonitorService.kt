package id.cuacaakurat.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * User-started foreground service. Android displays an ongoing notification
 * while location-aware weather monitoring is enabled.
 */
class WeatherMonitorService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private var lastFetchAt = 0L

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            val prefs = getSharedPreferences("weather", MODE_PRIVATE)
            prefs.edit().putString("lat", loc.latitude.toString()).putString("lon", loc.longitude.toString()).apply()
            val now = System.currentTimeMillis()
            if (now - lastFetchAt >= FETCH_INTERVAL_MS) {
                lastFetchAt = now
                checkWeather(loc.latitude, loc.longitude)
            }
        }
    }

    private val fallbackCheck = object : Runnable {
        override fun run() {
            val p = getSharedPreferences("weather", MODE_PRIVATE)
            val lat = p.getString("lat", "-6.2088")?.toDoubleOrNull() ?: -6.2088
            val lon = p.getString("lon", "106.8456")?.toDoubleOrNull() ?: 106.8456
            checkWeather(lat, lon)
            handler.postDelayed(this, FETCH_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, serviceNotification("Memulai pemantauan cuaca..."))
        startLocationUpdates()
        handler.post(fallbackCheck)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startLocationUpdates() {
        val fine = ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return
        try {
            val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, LOCATION_INTERVAL_MS)
                .setMinUpdateIntervalMillis(LOCATION_INTERVAL_MS)
                .build()
            fused.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        } catch (_: SecurityException) { }
    }

    private fun checkWeather(lat: Double, lon: Double) {
        scope.launch {
            try {
                val p = getSharedPreferences("weather", MODE_PRIVATE)
                val place = try {
                    Geocoder(this@WeatherMonitorService, Locale("id", "ID")).getFromLocation(lat, lon, 1)?.firstOrNull()?.subAdminArea
                        ?: Geocoder(this@WeatherMonitorService, Locale("id", "ID")).getFromLocation(lat, lon, 1)?.firstOrNull()?.locality
                        ?: p.getString("place", "Lokasi Anda") ?: "Lokasi Anda"
                } catch (_: Exception) { p.getString("place", "Lokasi Anda") ?: "Lokasi Anda" }
                p.edit().putString("place", place).apply()
                val weather = WeatherApi.load(lat, lon, place)
                showRainNotification(this@WeatherMonitorService, weather)
                showHeatNotification(this@WeatherMonitorService, weather)
                val summary = "Aktif • ${weather.temp}°C • terasa ${weather.feels}°C • ${weather.place}"
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, serviceNotification(summary))
            } catch (_: Exception) {
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, serviceNotification("Aktif • menunggu koneksi/data cuaca"))
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Pemantauan Cuaca", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun serviceNotification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Cuaca Akurat berjalan")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    override fun onDestroy() {
        handler.removeCallbacks(fallbackCheck)
        try { fused.removeLocationUpdates(locationCallback) } catch (_: Exception) { }
        scope.cancel()
        getSharedPreferences("weather", MODE_PRIVATE).edit().putBoolean("monitoring", false).apply()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "id.cuacaakurat.app.STOP_MONITOR"
        private const val CHANNEL_ID = "monitor_service"
        private const val NOTIFICATION_ID = 7001
        private const val LOCATION_INTERVAL_MS = 5 * 60 * 1000L
        private const val FETCH_INTERVAL_MS = 10 * 60 * 1000L
    }
}
