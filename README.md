# Cuaca Akurat 🌦️

Aplikasi Android untuk memantau kondisi cuaca dan memperkirakan potensi hujan sedini mungkin.

## Fitur
- Kondisi saat ini: suhu, suhu terasa, kelembapan, angin, dan tutupan awan.
- Estimasi hujan 15-menit untuk hingga 3 jam berikutnya (jika tersedia dari model).
- Probabilitas dan estimasi presipitasi per jam.
- Peringatan dini BMKG (CAP/nowcast) sebagai informasi pendukung.
- Lokasi perangkat melalui izin lokasi; koordinat awal Jakarta dipakai sebelum lokasi diberikan.
- Notifikasi potensi hujan ketika aplikasi memperbarui data.

## Sumber data dan batas akurasi
- **Open-Meteo Forecast API**: prakiraan multi-model, kondisi saat ini, data presipitasi 15-menit dan probabilitas per jam.
- **BMKG**: RSS peringatan dini cuaca nowcast Indonesia. BMKG wajib dicantumkan sebagai sumber saat menggunakan data terbuka BMKG. Batas akses feed: 60 permintaan/menit/IP.
- Data 15-menit Open-Meteo untuk Indonesia dapat berupa interpolasi dari data per jam karena produk model 15-menit beresolusi tinggi hanya tersedia di wilayah tertentu. Ini bukan pembacaan radar hujan langsung.
- Waktu mulai hujan merupakan estimasi model, bukan jaminan. Radar, kondisi lokal, dan perubahan atmosfer dapat menyebabkan hasil berbeda.

## Menjalankan
1. Buka folder ini menggunakan Android Studio (Jellyfish atau lebih baru).
2. Gunakan JDK 17 dan Android SDK 35.
3. Sinkronkan Gradle, lalu jalankan konfigurasi `:app` pada perangkat Android atau emulator (Android 8.0+).
4. Izinkan akses lokasi agar prakiraan sesuai posisi perangkat. Izinkan notifikasi untuk menerima pemberitahuan saat aplikasi melakukan pembaruan.

## Build APK
Dari Android Studio: **Build > Build Bundle(s) / APK(s) > Build APK(s)**.

## Endpoint
- Open-Meteo: https://api.open-meteo.com/v1/forecast
- BMKG nowcast: https://www.bmkg.go.id/alerts/nowcast/id
- Informasi prakiraan BMKG: https://www.bmkg.go.id/data/prakiraan-cuaca

## Lisensi dan atribusi
Open-Meteo data is licensed under CC BY 4.0; see https://open-meteo.com/en/features#terms.
Data peringatan dini cuaca BMKG ditampilkan dengan atribusi **BMKG (Badan Meteorologi, Klimatologi, dan Geofisika)**.


## Pemantauan otomatis di latar belakang
- Tekan **Aktifkan pemantauan otomatis** di aplikasi untuk memulai foreground location service.
- Selama aktif, Android menampilkan notifikasi permanen **Cuaca Akurat berjalan**. Layanan mengambil pembaruan lokasi berkala dan memeriksa data cuaca sekitar setiap 10 menit.
- Tekan **Hentikan pemantauan** untuk mematikan layanan.
- Izin lokasi dan notifikasi harus diberikan. Mulai layanan saat aplikasi terlihat; Android membatasi cara layanan lokasi dapat dimulai dari latar belakang.
- Untuk pemantauan yang lebih konsisten, izinkan aplikasi berjalan tanpa pembatasan baterai di pengaturan Android/perangkat.
- Setelah perangkat restart, pengguna perlu membuka aplikasi dan mengaktifkan pemantauan lagi. Android/OEM dapat menghentikan layanan, menunda jaringan, atau membatasi lokasi; tidak ada jaminan pembaruan per detik.
- Prakiraan sumber data tidak selalu berubah setiap kali aplikasi meminta data. Interval pengecekan 10 menit bukan berarti model cuaca diperbarui setiap 10 menit.
