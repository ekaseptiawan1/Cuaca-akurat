package id.cuacaakurat.app

import kotlin.math.pow
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Navy = Color(0xFF102A43)
private val Blue = Color(0xFF2878E8)
private val Sky = Color(0xFFEAF3FF)
private val Muted = Color(0xFF718096)
private val Page = Color(0xFFF3F6FB)

data class RainPoint(val time: String, val amount: Double)
data class NearbyForecast(val label: String, val distanceKm: Double, val probability: Int, val rainMm: Double, val temperature: Int, val wind: Int)
data class Weather(
    val place: String, val temp: Int, val feels: Int, val humidity: Int,
    val wind: Int, val cloud: Int, val currentRain: Double,
    val nextRainMinutes: Int?, val nextRainAmount: Double,
    val hourlyProbability: Int, val points: List<RainPoint>,
    val updated: String, val warning: String?, val uv: Double, val heatForecast: Int,
    val forecastFeels: Int, val heatRisk: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createChannel()
        // Pulihkan pemantauan yang sebelumnya diaktifkan pengguna.
        // Layanan foreground berjalan terpisah dari layar aplikasi.
        val prefs = getSharedPreferences("weather", Context.MODE_PRIVATE)
        val monitoringEnabled = prefs.getBoolean("monitoring", false)
        val locationGranted =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val notificationGranted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (monitoringEnabled && locationGranted && notificationGranted) {
            ContextCompat.startForegroundService(this, Intent(this, WeatherMonitorService::class.java))
        }
        setContent { WeatherScreen(this) }
    }
    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel("rain_alerts", "Peringatan Hujan", NotificationManager.IMPORTANCE_HIGH)
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
            manager.createNotificationChannel(NotificationChannel("heat_alerts", "Peringatan Panas", NotificationManager.IMPORTANCE_HIGH))
            manager.createNotificationChannel(NotificationChannel("monitor_service", "Pemantauan Cuaca", NotificationManager.IMPORTANCE_LOW))
        }
    }
}

@Composable
private fun WeatherScreen(context: Context) {
    var weather by remember { mutableStateOf<Weather?>(null) }
    var nearby by remember { mutableStateOf<List<NearbyForecast>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var place by remember { mutableStateOf("Lokasi Anda") }
    var lat by remember { mutableDoubleStateOf(-6.2088) }
    var lon by remember { mutableDoubleStateOf(106.8456) }
    var monitoring by remember { mutableStateOf(context.getSharedPreferences("weather", Context.MODE_PRIVATE).getBoolean("monitoring", false)) }
    var startMonitoringAfterPermission by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            loading = true; error = null
            context.getSharedPreferences("weather", Context.MODE_PRIVATE).edit().putString("place", place).putString("lat", lat.toString()).putString("lon", lon.toString()).apply()
            try {
                weather = withContext(Dispatchers.IO) { WeatherApi.load(lat, lon, place) }
                nearby = withContext(Dispatchers.IO) { WeatherApi.loadNearby(lat, lon) }
                weather?.let { showRainNotification(context, it); showHeatNotification(context, it) }
            } catch (e: Exception) { error = "Tidak dapat memuat cuaca. Periksa internet lalu coba lagi." }
            loading = false
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true || result[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            val client = LocationServices.getFusedLocationProviderClient(context)
            try {
                client.lastLocation.addOnSuccessListener { loc ->
                    if (loc != null) {
                        lat = loc.latitude; lon = loc.longitude
                        scope.launch {
                            place = withContext(Dispatchers.IO) {
                                try { Geocoder(context, Locale("id", "ID")).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.subAdminArea
                                    ?: Geocoder(context, Locale("id", "ID")).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.locality ?: "Lokasi Anda"
                                } catch (_: Exception) { "Lokasi Anda" }
                            }
                            refresh()
                        }
                    } else refresh()
                }
            } catch (_: SecurityException) { refresh() }
            if (startMonitoringAfterPermission) {
                val notificationGranted = Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                if (notificationGranted) {
                    val startIntent = Intent(context, WeatherMonitorService::class.java)
                    context.getSharedPreferences("weather", Context.MODE_PRIVATE).edit().putBoolean("monitoring", true)
                        .putString("lat", lat.toString()).putString("lon", lon.toString()).putString("place", place).apply()
                    ContextCompat.startForegroundService(context, startIntent)
                    monitoring = true
                } else {
                    error = "Izin notifikasi diperlukan agar informasi cuaca saat berpindah lokasi dapat ditampilkan."
                }
                startMonitoringAfterPermission = false
            }
        } else {
            startMonitoringAfterPermission = false
            refresh()
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Surface(color = Page, modifier = Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Text("CUACA AKURAT", color = Blue, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
                        Text("Cuaca hari ini", color = Navy, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                        Text("Pantau kondisi dan potensi hujan di sekitar", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { refresh() }) { Icon(Icons.Default.Refresh, "Perbarui", tint = Blue) }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.LocationOn, null, tint = Blue)
                    Text(place, color = Muted, modifier = Modifier.weight(1f))
                    TextButton(onClick = { permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)) }) { Text("Pakai lokasi saya") }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(22.dp), elevation = CardDefaults.cardElevation(defaultElevation = 1.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (monitoring) "Pemantauan otomatis aktif" else "Pemantauan otomatis nonaktif", color = Navy, fontWeight = FontWeight.Bold)
                        Text("Saat aktif, aplikasi memeriksa cuaca setiap 10 menit dan memantau lokasi sekitar setiap 5 menit. Jika berpindah minimal 1,2 km, aplikasi memberi info arah (utara, selatan, timur, barat, dan diagonal), nama area, suhu, serta potensi hujan. Android dapat membatasi proses saat hemat baterai.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        Text("Izin yang diperlukan: lokasi (presisi disarankan) dan notifikasi. Izin lokasi latar belakang terpisah tidak diminta; pemantauan berjalan sebagai layanan foreground dengan notifikasi permanen selama Anda mengaktifkannya.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        Button(onClick = {
                            val intent = Intent(context, WeatherMonitorService::class.java)
                            if (monitoring) { intent.action = WeatherMonitorService.ACTION_STOP; context.startService(intent); monitoring = false; context.getSharedPreferences("weather", Context.MODE_PRIVATE).edit().putBoolean("monitoring", false).apply() }
                            else {
                                val locationGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                val notificationGranted = Build.VERSION.SDK_INT < 33 ||
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                                if (locationGranted && notificationGranted) {
                                    context.getSharedPreferences("weather", Context.MODE_PRIVATE).edit().putBoolean("monitoring", true).putString("lat", lat.toString()).putString("lon", lon.toString()).putString("place", place).apply()
                                    ContextCompat.startForegroundService(context, intent); monitoring = true
                                } else {
                                    startMonitoringAfterPermission = true
                                    permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS))
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = if (monitoring) Color(0xFFB42318) else Blue)) { Text(if (monitoring) "Hentikan pemantauan" else "Aktifkan pemantauan otomatis") }
                    }
                }
            }
            if (loading && weather == null) item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            error?.let { msg -> item { Text(msg, color = Color(0xFFB42318)) } }
            weather?.let { w ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1767D2)), shape = RoundedCornerShape(30.dp), elevation = CardDefaults.cardElevation(defaultElevation = 5.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("KONDISI SEKARANG  •  ${w.place.uppercase()}", color = Color(0xFFD8E9FF), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Text("☀  ${w.temp}°", color = Color.White, style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.ExtraBold)
                            Text("Terasa seperti ${w.feels}°C", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Kelembapan ${w.humidity}%  •  Angin ${w.wind} km/j", color = Color(0xFFE2EEFF))
                            Text("Tutupan awan ${w.cloud}%", color = Color(0xFFD8E9FF))
                            Text("Diperbarui: ${w.updated}", color = Color(0xFFB9D8FF), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                item {
                    val imminent = w.nextRainMinutes != null && w.nextRainMinutes <= 60
                    Card(colors = CardDefaults.cardColors(containerColor = if (imminent) Color(0xFFFFF0E8) else Sky), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (imminent) Icons.Default.Warning else Icons.Default.LocationOn, null, tint = if (imminent) Color(0xFFC2410C) else Blue)
                                Spacer(Modifier.width(8.dp))
                                Text("PERINGATAN HUJAN", color = Navy, fontWeight = FontWeight.Bold)
                            }
                            if (w.nextRainMinutes != null) {
                                Text(if (w.nextRainMinutes <= 60) "Potensi hujan dalam sekitar ${w.nextRainMinutes} menit" else "Potensi hujan terdeteksi", color = Navy, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text("Estimasi presipitasi: ${"%.1f".format(w.nextRainAmount)} mm • Probabilitas per jam: ${w.hourlyProbability}%", color = Muted)
                            } else {
                                Text("Belum ada sinyal hujan dalam data 3 jam ke depan.", color = Navy, style = MaterialTheme.typography.titleMedium)
                                Text("Tetap pantau perubahan awan dan peringatan BMKG.", color = Muted)
                            }
                            w.warning?.let { Text("BMKG: $it", color = Color(0xFF9A3412), fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("PETA POTENSI HUJAN DI SEKITAR", color = Navy, fontWeight = FontWeight.Bold)
                        Text("Pantauan 25 titik pada area sekitar 12 × 12 km, dengan jarak antar titik sekitar 3 km dari lokasi Anda. Pilih titik untuk melihat peluang hujan, curah hujan, suhu, dan angin.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        if (nearby.isEmpty()) {
                            Text("Data wilayah sekitar belum tersedia. Tekan Perbarui cuaca.", color = Muted)
                        } else {
                            nearby.chunked(5).forEach { rowPoints ->
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    rowPoints.forEach { point ->
                                        val riskColor = when {
                                            point.probability >= 70 || point.rainMm >= 1.0 -> Color(0xFFFFD9D2)
                                            point.probability >= 40 || point.rainMm > 0.1 -> Color(0xFFFFEFC2)
                                            else -> Color(0xFFDDF3E5)
                                        }
                                        Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = riskColor), shape = RoundedCornerShape(12.dp)) {
                                            Column(modifier = Modifier.padding(vertical = 9.dp, horizontal = 3.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(point.label, color = Navy, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                                                Text("${point.probability}%", color = Navy, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                                                Text("${"%.1f".format(point.rainMm)} mm", color = Navy, style = MaterialTheme.typography.labelSmall)
                                                Text("${point.temperature}°", color = Muted, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("🟢 Rendah", color = Muted, style = MaterialTheme.typography.labelSmall)
                                Text("🟡 Sedang", color = Muted, style = MaterialTheme.typography.labelSmall)
                                Text("🔴 Tinggi", color = Muted, style = MaterialTheme.typography.labelSmall)
                            }
                            nearby.maxByOrNull { maxOf(it.probability.toDouble(), it.rainMm * 20) }?.let {
                                Text("Titik paling berpotensi: ${it.label} • peluang ${it.probability}% • ${"%.1f".format(it.rainMm)} mm", color = Navy, fontWeight = FontWeight.SemiBold)
                            }
                            Text("Setiap kotak mewakili titik prakiraan model, bukan batas administrasi atau pengamatan radar. Jarak antar titik sekitar 3 km; cakupan efektif dapat berubah mengikuti resolusi model.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item {
                    Text("POTENSI PANAS 1 JAM KE DEPAN", color = Navy, fontWeight = FontWeight.Bold)
                    Card(colors = CardDefaults.cardColors(containerColor = if (w.heatRisk == "Tinggi" || w.heatRisk == "Ekstrem") Color(0xFFFFF0E8) else Color(0xFFFFF8E7)), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Terasa ${w.forecastFeels}°C • suhu ${w.heatForecast}°C", color = Navy, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("Risiko panas: ${w.heatRisk} • Indeks UV: ${"%.1f".format(w.uv)}", color = Muted)
                            Text(when (w.heatRisk) { "Ekstrem" -> "Hindari aktivitas luar ruangan. Cari tempat teduh dan cukup minum."; "Tinggi" -> "Batasi aktivitas berat di luar, gunakan pelindung matahari dan minum air."; "Sedang" -> "Gunakan pelindung matahari jika beraktivitas di luar."; else -> "Risiko panas relatif rendah berdasarkan prakiraan saat ini." }, color = Navy)
                            Text("Estimasi berdasarkan prakiraan per jam, bukan pengukuran suhu setiap 15 menit.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text("POTENSI HUJAN 3 JAM KE DEPAN", color = Navy, fontWeight = FontWeight.Bold)
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(24.dp), elevation = CardDefaults.cardElevation(defaultElevation = 1.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (w.points.isEmpty()) Text("Data interval 15 menit tidak tersedia untuk lokasi ini.", color = Muted)
                            w.points.forEach { p ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(p.time, color = Muted, modifier = Modifier.width(58.dp))
                                    LinearProgressIndicator(progress = { (p.amount / 5.0).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.weight(1f).height(8.dp), color = Blue, trackColor = Sky)
                                    Text(" ${"%.1f".format(p.amount)} mm", color = Navy, modifier = Modifier.width(65.dp))
                                }
                            }
                        }
                    }
                }
                item {
                    Text("SUMBER & METODOLOGI", color = Navy, fontWeight = FontWeight.Bold)
                    Text("Prakiraan model Open-Meteo (data multi-model) dan peringatan dini BMKG. Data 15-menit di luar wilayah model beresolusi tinggi dapat berupa interpolasi, bukan radar hujan langsung. Waktu kedatangan hujan adalah estimasi, bukan jaminan.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                Button(onClick = { refresh() }, enabled = !loading, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
                    if (loading) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Perbarui cuaca")
                }
            }
        }
    }
}

internal object WeatherApi {
    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = 12000
        return try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }
    fun load(lat: Double, lon: Double, place: String): Weather {
        val query = "latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,cloud_cover,wind_speed_10m,uv_index&hourly=precipitation_probability,precipitation,temperature_2m,apparent_temperature,uv_index&minutely_15=precipitation&forecast_minutely_15=12&forecast_hours=3&timezone=auto"
        val json = JSONObject(get("https://api.open-meteo.com/v1/forecast?$query"))
        val current = json.getJSONObject("current")
        val hourly = json.getJSONObject("hourly")
        val probability = hourly.getJSONArray("precipitation_probability")
        val hourlyRain = hourly.getJSONArray("precipitation")
        val forecastTemp = hourly.optJSONArray("temperature_2m")
        val forecastFeelsArray = hourly.optJSONArray("apparent_temperature")
        val forecastUv = hourly.optJSONArray("uv_index")
        val heatTemp = forecastTemp?.optDouble(0, current.optDouble("temperature_2m")) ?: current.optDouble("temperature_2m")
        val heatFeels = forecastFeelsArray?.optDouble(0, current.optDouble("apparent_temperature")) ?: current.optDouble("apparent_temperature")
        val uv = current.optDouble("uv_index", forecastUv?.optDouble(0, 0.0) ?: 0.0)
        val heatRisk = when { heatFeels >= 40 || uv >= 11 -> "Ekstrem"; heatFeels >= 35 || uv >= 8 -> "Tinggi"; heatFeels >= 32 || uv >= 6 -> "Sedang"; else -> "Rendah" }
        val prob = if (probability.length() > 0 && !probability.isNull(0)) probability.optInt(0) else 0
        val minutely = json.optJSONObject("minutely_15")
        val times = minutely?.optJSONArray("time")
        val rain = minutely?.optJSONArray("precipitation")
        val points = mutableListOf<RainPoint>()
        var next: Int? = null
        var nextAmount = 0.0
        if (times != null && rain != null) {
            for (i in 0 until minOf(times.length(), rain.length(), 12)) {
                val amount = rain.optDouble(i, 0.0)
                val time = times.optString(i)
                val short = if (time.length >= 16) time.substring(11, 16) else time
                points.add(RainPoint(short, amount))
                if (next == null && amount >= 0.1) { next = (i + 1) * 15; nextAmount = amount }
            }
        }
        val warning = try { findBmkgWarning(place) } catch (_: Exception) { null }
        return Weather(place, current.optDouble("temperature_2m").toInt(), current.optDouble("apparent_temperature").toInt(),
            current.optInt("relative_humidity_2m"), current.optDouble("wind_speed_10m").toInt(),
            current.optInt("cloud_cover"), current.optDouble("precipitation"), next, nextAmount, prob,
            points, SimpleDateFormat("HH:mm", Locale("id", "ID")).format(Date()), warning, uv, heatTemp.toInt(), heatFeels.toInt(), heatRisk)
    }
    fun loadNearby(centerLat: Double, centerLon: Double): List<NearbyForecast> {
        // 5x5 grid, approximately 3 km between points, centered on the user's location.
        val labels = listOf(
            "Barat Daya", "Selatan", "Selatan", "Selatan", "Tenggara",
            "Barat Daya", "Barat", "Selatan", "Timur", "Tenggara",
            "Barat", "Barat", "Anda", "Timur", "Timur",
            "Barat Laut", "Barat", "Utara", "Timur", "Timur Laut",
            "Barat Laut", "Utara", "Utara", "Utara", "Timur Laut"
        )
        val coords = mutableListOf<Pair<Double, Double>>()
        for (row in -2..2) for (col in -2..2) {
            val dLat = row * 0.027
            val dLon = col * 0.027 / kotlin.math.cos(Math.toRadians(centerLat)).coerceAtLeast(0.2)
            coords.add((centerLat + dLat) to (centerLon + dLon))
        }
        val latitudes = coords.joinToString(",") { "%.5f".format(Locale.US, it.first) }
        val longitudes = coords.joinToString(",") { "%.5f".format(Locale.US, it.second) }
        val query = "latitude=$latitudes&longitude=$longitudes&current=temperature_2m,wind_speed_10m,precipitation&hourly=precipitation_probability,precipitation&forecast_hours=3&timezone=auto"
        val locations = org.json.JSONArray(get("https://api.open-meteo.com/v1/forecast?$query"))
        val output = mutableListOf<NearbyForecast>()
        for (i in 0 until minOf(locations.length(), coords.size)) {
            val item = locations.getJSONObject(i)
            val current = item.optJSONObject("current")
            val hourly = item.optJSONObject("hourly")
            val probabilities = hourly?.optJSONArray("precipitation_probability")
            val rainfall = hourly?.optJSONArray("precipitation")
            var maxProbability = 0
            var maxRain = 0.0
            if (probabilities != null) for (j in 0 until probabilities.length()) maxProbability = maxOf(maxProbability, probabilities.optInt(j, 0))
            if (rainfall != null) for (j in 0 until rainfall.length()) maxRain = maxOf(maxRain, rainfall.optDouble(j, 0.0))
            val distance = kotlin.math.sqrt(
                ((coords[i].first - centerLat) * 111.0).pow(2.0) +
                    ((coords[i].second - centerLon) * 111.0 * kotlin.math.cos(Math.toRadians(centerLat))).pow(2.0)
            )
            output.add(NearbyForecast(
                label = if (i == 12) "Anda" else labels[i],
                distanceKm = distance,
                probability = maxProbability,
                rainMm = maxRain,
                temperature = current?.optDouble("temperature_2m", 0.0)?.toInt() ?: 0,
                wind = current?.optDouble("wind_speed_10m", 0.0)?.toInt() ?: 0
            ))
        }
        return output
    }

    private fun findBmkgWarning(place: String): String? {
        val xml = get("https://www.bmkg.go.id/alerts/nowcast/id")
        val lower = xml.lowercase(Locale.ROOT)
        val key = place.lowercase(Locale.ROOT).split(" ").firstOrNull()?.takeIf { it.length > 3 } ?: return null
        if (!lower.contains(key)) return null
        val start = lower.indexOf(key)
        val excerpt = xml.substring(maxOf(0, start - 100), minOf(xml.length, start + 260))
            .replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
        return excerpt.takeIf { it.isNotBlank() }?.take(220)
    }
}

internal fun showHeatNotification(context: Context, w: Weather) {
    if (w.heatRisk != "Tinggi" && w.heatRisk != "Ekstrem") return
    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    val text = "Risiko panas ${w.heatRisk.lowercase()} di ${w.place}. Suhu terasa diperkirakan ${w.forecastFeels}°C; UV ${"%.1f".format(w.uv)}."
    val notification = NotificationCompat.Builder(context, "heat_alerts").setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Peringatan cuaca panas").setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build()
    context.getSystemService(NotificationManager::class.java).notify(102, notification)
}

internal fun showRainNotification(context: Context, w: Weather) {
    val minutes = w.nextRainMinutes ?: return
    if (minutes > 60) return
    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    val text = "Potensi hujan di ${w.place} sekitar ${minutes} menit lagi. Siapkan perlindungan hujan."
    val notification = NotificationCompat.Builder(context, "rain_alerts")
        .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Peringatan hujan dini")
        .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build()
    context.getSystemService(NotificationManager::class.java).notify(101, notification)
}
