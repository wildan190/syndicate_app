# Syndic Messenger — Design & Engineering Rules (`rules.md`)

## 1. Visual Identity: Premium Monochrome (Soft Geometry, Light Base)

Semua komponen UI pada `client_syndicate_messenger` **wajib** mengikuti gaya **Premium Monochrome**:
basis putih, monokrom (tanpa warna kromatik pada UI utama), namun dengan **geometri lembut**.

> Catatan revisi: aturan lama "Luxury BBM radius-less / anti-shadow / anti-blur" **sudah tidak berlaku**.
> Desain kaku (sudut tajam, garis hitam tebal, tanpa elevasi) dinilai kolot dan ditinggalkan.
> Acuan visual baru = mockup "SYNDIC — Premium Monochrome UI/UX Redesign".

### 1.1 Geometry & Elevation (Soft, bukan kaku)
- **Soft Corner Radius**: komponen **wajib** membulat lembut, bukan `0.dp`:
  - Kartu / panel: `16.dp`
  - Input & search field: `14.dp` (atau pill penuh)
  - Tombol aksi: `14.dp`; chip filter: **pill** (`RoundedCornerShape(50)`)
  - Avatar / monogram / dot presence: `CircleShape`
  - Dialog / sheet: `24.dp`
  - Bubble chat: `18.dp` (satu sudut lebih kecil sebagai "ekor")
- **Elevasi & Shadow Lembut**: kartu, FAB, dan panel mengambang memakai `Modifier.shadow(elevation = 2.dp–8.dp)` dengan `clip(shape)` — bukan garis hitam tebal. Shadow harus halus dan tersebar, bukan keras.
- **Blur / Frosted Glass**: overlay (dialog pratinjau, scrim) memakai **blur** (`Modifier.blur` pada konten belakang atau latar frosted semi-transparan), **DILARANG** scrim hitam pekat (`Color.Black.copy(alpha = 0.7+)`) sebagai latar dialog.
- **Hairline Border (opsional)**: garis `1.dp` (`#E4E4E7`) boleh dipakai sebagai aksen halus pada kartu/chip non-aktif, tetapi bukan lagi satu-satunya cara pemisahan.
- **Density**: padding terstruktur `12.dp` / `16.dp` / `20.dp`; aksen blok hitam solid dipakai untuk **status aktif** dan `PING!!!`.

### 1.2 Color Palette (White-Base Monokromatik)
Warna kromatik (biru, hijau, ungu, dsb.) tetap dilarang untuk UI utama:
- **Pure Alabaster (`#FFFFFF`)**: latar utama layar, top bar, bottom bar (white base).
- **Ivory Surface (`#FAFAFA`)**: permukaan kartu dan bubble pesan masuk.
- **Mist Elevated (`#F4F4F5`)**: input field, chip non-aktif, panel sekunder, latar letterbox layar besar.
- **Hairline Border (`#E4E4E7`)**: aksen garis halus struktural.
- **Obsidian Ink (`#09090B`)**: teks utama, ikon aktif, tombol/chip aktif (latar hitam, teks putih), blok `PING!!!`.
- **Graphite Muted (`#52525B`)**: subjudul, bio status, metadata sekunder.
- **Ash Gray (`#A1A1AA`)**: placeholder, label non-aktif, timestamp sekunder.
- Eksepsi fungsional boleh memakai warna sinyal (mis. hijau presence dot, merah status DND) — semata sebagai indikator status, bukan untuk branding.

### 1.3 Typography & Komponen Kunci
- **Top Bar**: latar putih, judul `SYNDIC` tebal hitam, aksen ikon garis tipis (mis. notifikasi). Bukan blok hitam.
- **Bottom Navigation**: latar putih dengan hairline atas, ikon garis geometris custom, item aktif berwarna `Obsidian Ink`, non-aktif `Ash Gray`. Boleh disertai pill/indikator lembut untuk item aktif.
- **Chip Filter**: kapsul — aktif = pill hitam teks putih, non-aktif = pill `Mist Elevated` teks `Graphite Muted`.
- **Monospace Protocol Accents**: PIN (`PIN: XXXXXXXX`), timestamp (`23:45`), status kirim (`[S]`, `[D]`, `[R]`), counter anggota (`12/30`) wajib `FontFamily.Monospace`.
- **Uppercase Tracked Headers**: header bagian memakai kapital dengan `letterSpacing = 1.5.sp–2.sp`; label tab navigasi boleh Title Case (`Chats`, `Kontak`, `Momen`, `Profil`).
- **`PING!!!` Signature**: blok hitam solid `#09090B` dengan teks putih `#FFFFFF`, disertai efek flash & getar saat diterima.
- **Bahasa UI**: gunakan Bahasa Indonesia.

---

## 2. Networking & Local USB Testing Rules
- **USB Port Forwarding**: Pengujian perangkat fisik via USB menggunakan `adb reverse tcp:4000 tcp:4000` agar `http://127.0.0.1:4000` di HP langsung terhubung ke backend Docker `syndic_core` di port `4000`.
- **Cleartext HTTP (Dev)**: `AndroidManifest.xml` wajib mengaktifkan `android:permission.INTERNET` dan `android:usesCleartextTraffic="true"` untuk komunikasi lokal HTTP/WebSocket selama fase development.
- **Server URL Flexibility**: URL backend default adalah `http://127.0.0.1:4000` (USB `adb reverse`) dan dapat diubah melalui pengaturan endpoint di layar login/profil jika menguji lewat jaringan Wi-Fi LAN.

---

## 3. Gerak & Transisi (Motion)
- **Navigasi Tab**: perpindahan antar tab memakai `HorizontalPager` (halaman bergeser mengikuti jari), bukan crossfade.
- **Masuk/Keluar Ruang Chat**: didukung **predictive back** (Android 13+, `android:enableOnBackInvokedCallback="true"`) dengan animasi slide yang mengikuti gesture back sistem.
- **Durasi**: 220–280 ms dengan `FastOutSlowInEasing`; hindari animasi kaku tanpa easing.
