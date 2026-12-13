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
    private var lastMovementAlertAt = 0L
    private var lastMovementLat: Double? = null
    private var lastMovementLon: Double? = null
    private var lastMovementRegion: String? = null

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            val prefs = getSharedPreferences("weather", MODE_PRIVATE)
            prefs.edit().putString("lat", loc.latitude.toString()).putString("lon", loc.longitude.toString()).apply()
            val now = System.currentTimeMillis()
            if (lastMovementLat == null || lastMovementLon == null) {
                lastMovementLat = loc.latitude
                lastMovementLon = loc.longitude
                lastMovementRegion = "Pusat"
            }
            val distance = distanceKm(lastMovementLat!!, lastMovementLon!!, loc.latitude, loc.longitude)
            val region = if (distance < MOVE_THRESHOLD_KM) "Pusat" else
                directionName(loc.latitude - lastMovementLat!!, loc.longitude - lastMovementLon!!)
            val direction = if (region != lastMovementRegion && now - lastMovementAlertAt >= MOVEMENT_COOLDOWN_MS) region else null
            if (direction != null) {
                lastMovementRegion = region
                lastMovementAlertAt = now
                lastFetchAt = now
                checkWeather(loc.latitude, loc.longitude, direction, distance)
            } else if (now - lastFetchAt >= FETCH_INTERVAL_MS) {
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
            getSharedPreferences("weather", MODE_PRIVATE).edit().putBoolean("monitoring", false).apply()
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

    private fun checkWeather(lat: Double, lon: Double, movementDirection: String? = null, distanceKm: Double = 0.0) {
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
                if (movementDirection != null) {
                    val rainInfo = if (weather.nextRainMinutes != null && weather.nextRainMinutes <= 180) {
                        "Potensi hujan sekitar ${weather.nextRainMinutes} menit lagi."
                    } else "Belum ada sinyal hujan dalam 3 jam ke depan."
                    val movementText = "Berpindah ke arah $movementDirection sejauh sekitar ${"%.1f".format(Locale.US, distanceKm)} km. ${weather.place}: ${weather.temp}°C, terasa ${weather.feels}°C, kelembapan ${weather.humidity}%, angin ${weather.wind} km/j. $rainInfo"
                    val alert = NotificationCompat.Builder(this@WeatherMonitorService, LOCATION_CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                        .setContentTitle("Cuaca di lokasi baru: ${weather.place}")
                        .setContentText(movementText)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(movementText))
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .setAutoCancel(true).build()
                    getSystemService(NotificationManager::class.java).notify(LOCATION_NOTIFICATION_ID, alert)
                }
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
            manager.createNotificationChannel(NotificationChannel(LOCATION_CHANNEL_ID, "Info Cuaca Saat Berpindah", NotificationManager.IMPORTANCE_DEFAULT))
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
        // Jangan menghapus status monitoring saat Android menghentikan proses.
        // START_STICKY memungkinkan Android mencoba membuat ulang layanan.
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Saat pengguna menutup kartu aplikasi dari Recent Apps, layanan foreground
        // tetap berjalan dengan notifikasi permanen.
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadius = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return earthRadius * 2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
    }

    private fun directionName(deltaLat: Double, deltaLon: Double): String {
        if (kotlin.math.abs(deltaLat) < 0.0001 && kotlin.math.abs(deltaLon) < 0.0001) return "Pusat"
        val angle = (Math.toDegrees(kotlin.math.atan2(deltaLon, deltaLat)) + 360.0) % 360.0
        return when ((angle / 45.0).toInt() % 8) {
            0 -> "Utara"
            1 -> "Timur Laut"
            2 -> "Timur"
            3 -> "Tenggara"
            4 -> "Selatan"
            5 -> "Barat Daya"
            6 -> "Barat"
            else -> "Barat Laut"
        }
    }

    companion object {
        const val ACTION_STOP = "id.cuacaakurat.app.STOP_MONITOR"
        private const val CHANNEL_ID = "monitor_service"
        private const val LOCATION_CHANNEL_ID = "location_updates"
        private const val NOTIFICATION_ID = 7001
        private const val LOCATION_NOTIFICATION_ID = 7002
        private const val MOVE_THRESHOLD_KM = 1.2
        private const val MOVEMENT_COOLDOWN_MS = 5 * 60 * 1000L
        private const val LOCATION_INTERVAL_MS = 5 * 60 * 1000L
        private const val FETCH_INTERVAL_MS = 10 * 60 * 1000L
    }
}
