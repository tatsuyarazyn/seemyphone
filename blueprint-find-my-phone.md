# Blueprint: Aplikasi Find My Phone Custom

## 1. Ringkasan Proyek

Aplikasi pelacak HP pribadi (Android) dengan fitur:
- Tracking lokasi berkala
- Capture foto diam-diam via kamera depan/belakang (on-demand, bukan live streaming)
- Icon aplikasi disembunyikan dari home screen
- Dashboard web untuk melihat lokasi + memicu capture

**Target device:** Android — HP pribadi milik sendiri, dan/atau HP orang tua (dengan sepengetahuan & izin orang tua sebagai pemilik device; icon disembunyikan hanya untuk mengecoh calon pencuri, bukan disembunyikan dari pemilik HP).
**Server:** VPS 512MB RAM / 10GB storage.

---

## 2. Arsitektur Sistem

```
┌─────────────────┐         WebSocket (command)         ┌──────────────────┐
│   Android App    │◄────────────────────────────────────│   Ktor Backend    │
│  (Kotlin, CameraX,│──────────────────────────────────►│  (Netty, 512MB)   │
│  FusedLocation)   │      REST (upload lokasi & foto)    │                    │
└─────────────────┘                                       └─────────┬────────┘
                                                                     │
                                                                     │ REST + WebSocket
                                                                     ▼
                                                           ┌──────────────────┐
                                                           │  Web Dashboard    │
                                                           │  (peta + galeri)  │
                                                           └──────────────────┘

Storage: SQLite (lokasi & auth token) + filesystem lokal (foto, ter-rotasi)
```

**Prinsip desain:** Semua komunikasi command real-time (misal "ambil foto sekarang") lewat 1 koneksi WebSocket yang standby dari HP ke server — bukan polling — supaya hemat baterai & resource server.

---

## 3. Backend (Ktor)

### Struktur project
```
backend/
├── src/main/kotlin/
│   ├── Application.kt          # entry point, konfigurasi Netty
│   ├── routes/
│   │   ├── AuthRoutes.kt       # login device & dashboard
│   │   ├── LocationRoutes.kt   # POST /location (upload dari HP)
│   │   ├── CaptureRoutes.kt    # POST /capture/trigger, POST /capture/upload
│   │   └── DeviceSocket.kt     # WebSocket handler command
│   ├── db/
│   │   ├── Database.kt         # setup SQLite (Exposed ORM)
│   │   └── Tables.kt           # schema
│   └── storage/
│       └── PhotoStorage.kt     # simpan + rotasi foto lokal
├── resources/
│   └── application.conf
└── Dockerfile
```

### Endpoint utama
| Method | Path | Fungsi |
|---|---|---|
| POST | `/auth/device` | HP register/login pakai token unik |
| POST | `/auth/dashboard` | Login dashboard (kamu) pakai password |
| POST | `/location` | HP kirim koordinat berkala |
| GET | `/location/latest` | Dashboard ambil lokasi terbaru |
| GET | `/location/history` | Riwayat lokasi (untuk jejak di peta) |
| WS | `/ws/device` | Koneksi standby dari HP, nerima command |
| WS | `/ws/dashboard` | Koneksi dashboard, kirim command "capture"/"ring"/"stop_ring" |
| POST | `/capture/upload` | HP upload hasil foto (multipart) |
| GET | `/capture/list` | Dashboard ambil daftar foto |

### Konfigurasi hemat resource (512MB)
```
# start.sh
java -Xmx256m -Xms128m -jar backend.jar
```
- SQLite dipakai untuk lokasi & metadata foto → nyaris 0 overhead dibanding Postgres.
- Foto disimpan sebagai file JPEG (resize max 1080px, quality 75%), path-nya dicatat di SQLite.
- Auto-rotasi: simpan maksimal 50 foto terakhir, hapus otomatis yang lebih lama.
- Reverse proxy pakai **Caddy** (HTTPS otomatis, ringan).

### Skema database (sederhana)
```sql
CREATE TABLE devices (
  id TEXT PRIMARY KEY,
  token TEXT NOT NULL,
  last_seen INTEGER
);

CREATE TABLE locations (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT,
  lat REAL, lng REAL,
  accuracy REAL,
  timestamp INTEGER
);

CREATE TABLE captures (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT,
  file_path TEXT,
  camera_facing TEXT, -- 'front' / 'back'
  timestamp INTEGER
);
```

---

## 4. Android App

### Struktur project
```
app/
├── service/
│   ├── LocationService.kt      # Foreground Service, kirim lokasi tiap interval
│   ├── SocketService.kt        # koneksi WebSocket standby, terima command
│   ├── CaptureManager.kt       # CameraX headless capture (no preview UI)
│   └── RingManager.kt          # putar alarm suara, override silent/vibrate mode
├── ui/
│   └── SetupActivity.kt        # halaman setup awal (pairing token, minta izin)
├── receiver/
│   └── BootReceiver.kt         # auto-start service setelah reboot
└── util/
    └── IconHider.kt            # toggle visibility launcher icon
```

### Alur kerja
1. **Setup pertama kali:** buka app normal → masukin token pairing dari dashboard → kasih semua izin (lokasi, kamera, notifikasi) → app sembunyikan sendiri icon-nya.
2. **Background service jalan terus:**
   - `LocationService`: kirim lokasi tiap N menit ke `/location`
   - `SocketService`: standby nerima command dari server via WebSocket
3. **Saat command "capture" diterima:**
   - `CaptureManager` buka kamera lewat CameraX **tanpa preview/UI** (pakai `ImageCapture` use case headless)
   - Ambil 1 foto → compress → upload ke `/capture/upload`
4. **Saat command "ring" diterima:**
   - `RingManager` set `AudioManager` ke mode `STREAM_ALARM` dengan volume max (override silent/vibrate)
   - Putar alarm loop terus sampai command "stop_ring" diterima dari dashboard, atau HP disentuh (misal ada sensor proximity/accelerometer sebagai trigger stop otomatis, opsional)
5. **Reboot HP:** `BootReceiver` otomatis start ulang service.

### Sembunyikan icon
```kotlin
// IconHider.kt
fun hideLauncherIcon(context: Context) {
    val componentName = ComponentName(context, "com.yourapp.MainActivityAlias")
    context.packageManager.setComponentEnabledSetting(
        componentName,
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP
    )
}
```

### Izin yang dibutuhkan (`AndroidManifest.xml`)
- `ACCESS_FINE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`
- `CAMERA`
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `FOREGROUND_SERVICE_CAMERA`
- `RECEIVE_BOOT_COMPLETED`
- `POST_NOTIFICATIONS` (Android 13+)

**Catatan realistis:** Notifikasi foreground service & indikator kamera (titik hijau status bar) tetap muncul di Android 12+ — ini pembatasan sistem yang tidak bisa dihilangkan dari aplikasi manapun.

---

## 5. Web Dashboard

- **Peta lokasi:** Leaflet.js (ringan, gratis, gak butuh API key seperti Google Maps)
- **Galeri capture:** grid foto terbaru + tombol "Capture Now"
- **Auth:** login sederhana (password + session token)
- **Realtime:** WebSocket ke `/ws/dashboard` supaya lokasi & foto update otomatis tanpa refresh

---

## 6. Roadmap Implementasi (disarankan urutan)

1. Backend: setup Ktor + SQLite + endpoint auth & location
2. Android: LocationService + kirim lokasi ke backend (tes dulu tanpa fitur kamera/hide icon)
3. Backend: endpoint capture + WebSocket command
4. Android: CaptureManager + SocketService
5. Dashboard: peta + galeri
6. Android: IconHider + BootReceiver (paling akhir, biar gampang di-debug pas development)
7. Deploy ke VPS (Docker + Caddy)

---

## 7. Catatan Keamanan & Batasan

- Pastikan endpoint `/location` dan `/capture` pakai token auth per-device, jangan terbuka publik.
- Enkripsi foto saat disimpan di server (opsional, tapi disarankan karena data sensitif).
- Indikator kamera & notifikasi foreground service tidak bisa disembunyikan total — ini proteksi bawaan Android, bukan bug.
- Simpan backup token pairing di tempat aman — kalau hilang, sulit reset device tanpa akses fisik ke HP.
