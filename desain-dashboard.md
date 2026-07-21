# Desain Dashboard — Find My Phone

## 1. Konsep

Dashboard ini dirancang seperti panel monitoring/operasional ("control room"), bukan landing page marketing. Fokus utama: peta lokasi & status device harus bisa dibaca sekilas, tanpa noise visual.

---

## 2. Palet Warna

| Warna | Hex | Fungsi |
|---|---|---|
| Charcoal gelap | `#12161C` | Background utama |
| Panel/card | `#1B212B` | Background card (status, galeri) |
| Teks utama | `#E8EAED` | Judul, isi utama |
| Teks sekunder | `#8992A1` | Label, timestamp |
| Teal | `#3FC6B0` | Status "online/aktif" |
| Amber | `#F2B33D` | Alert (baterai lemah, offline, alarm aktif) |

Background gelap dipilih supaya peta dan foto capture — yang justru penuh warna — jadi pusat perhatian, bukan kalah sama chrome UI.

---

## 3. Tipografi

- **IBM Plex Mono** — untuk data teknis: koordinat GPS, timestamp, ID device. Memberi kesan presisi & instrumen.
- **Inter** — untuk body text, label tombol, deskripsi. Tetap gampang dibaca di ukuran kecil.

---

## 4. Layout

```
┌─────────────────────────────┬───────────────┐
│                              │  Status Card   │
│                              │  ● Online      │
│      PETA (Leaflet)          │  🔋 82%        │
│      full-height, dominan    │  📍 update 2m  │
│                              │                │
│                              │  [ Capture ]   │
│                              │  [ Bunyikan ]  │
├─────────────────────────────┴───────────────┤
│  Galeri foto (strip horizontal, scroll)      │
└───────────────────────────────────────────────┘
```

- **Peta**: dominan, full-height di sisi kiri/tengah, live update posisi device.
- **Panel status**: kanan, isinya status koneksi, baterai, waktu update terakhir, dan tombol aksi (Capture, Bunyikan HP).
- **Galeri**: strip horizontal di bawah, scroll ke samping, menampilkan hasil capture terbaru dulu.

---

## 5. Elemen Signature

Titik status device (`● Online`) diberi animasi **pulse** (seperti detak jantung) yang menyala setiap kali ada ping lokasi baru masuk dari HP — membuat dashboard terasa "hidup" dan real-time, bukan data statis.

---

## 6. Tombol Aksi

| Tombol | Aksi |
|---|---|
| **Capture** | Kirim command foto diam-diam, hasil muncul di galeri |
| **Bunyikan HP** | Kirim command alarm suara (override silent mode), berubah jadi tombol **Stop** selama alarm aktif |

Saat alarm aktif, status card berubah warna aksen ke amber (`#F2B33D`) sebagai indikator visual bahwa HP sedang berbunyi.

---

## 7. Microcopy & Empty State

- Belum ada foto: *"Belum ada capture. Klik tombol di atas buat ambil foto sekarang."*
- Device offline: *"Device terakhir terlihat [waktu] lalu di [lokasi]."* (bukan cuma "Offline" polos)
- Gagal kirim command: *"Command gagal terkirim — device sedang offline."* (jelas apa yang terjadi, bukan pesan generik)

---

## 8. Responsif

Di layar sempit (mobile), layout berubah jadi tumpukan vertikal: peta di atas (tinggi tetap, misal 50vh), status card di bawahnya, galeri paling bawah — supaya tetap bisa dipantau dari HP lain juga.
