# Panduan Membuat File APK Gratis (Tanpa Android Studio & Tanpa Expired)

Folder `android-apk` ini adalah source code aplikasi Android **Smart Presensi Universal**.
Cukup **1 file APK** ini dapat dibagikan ke sekolah mana saja — saat pertama kali dibuka, guru/wali murid tinggal klik **Scan QR Code Portal Sekolah** (dari fitur QR Code di `portal.html`) atau menempelkan **Link Portal Sekolah** sekali saja.

---

## Cara Menghasilkan File `.apk` Gratis Lewat GitHub (2–3 Menit)

Anda tidak perlu menginstal Android Studio di laptop. GitHub akan meng-compile source code ini menjadi `.apk` secara otomatis di cloud (**100% gratis**).

### Langkah 1: Buat Akun & Repository di GitHub
1. Buka [https://github.com](https://github.com) lalu daftar/login (gratis).
2. Klik ikon **+** di pojok kanan atas → pilih **New repository**.
3. Isi **Repository name**, misalnya `smart-presensi-apk`.
4. Pilih **Public** (atau Private, keduanya gratis untuk build APK), lalu klik **Create repository**.

### Langkah 2: Upload Isi Folder `android-apk` ke GitHub
1. Di halaman repository baru Anda, klik tautan **uploading an existing file**.
2. Buka folder `H:\presensi\NEW UPDATE\android-apk\` di Windows Explorer.
3. Pilih **SEMUA file dan folder di dalam `android-apk`** (termasuk folder `.github`, `app`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`), lalu seret (*drag & drop*) ke halaman GitHub tersebut.
   > **Penting:** Pastikan folder `.github` ikut terunggah agar tombol build otomatis muncul. Jika di Windows folder `.github` tidak terlihat, aktifkan **View → Show → Hidden items** di File Explorer.
4. Klik tombol hijau **Commit changes** di bagian bawah halaman.

### Langkah 3: Tunggu Build Selesai & Unduh APK
1. Klik tab **Actions** di bagian atas halaman repository GitHub Anda.
2. Anda akan melihat workflow bernama **Build Smart Presensi APK** sedang berjalan (ikon kuning berputar).
   - Jika belum otomatis berjalan, klik **Build Smart Presensi APK** di sebelah kiri → klik **Run workflow**.
3. Tunggu sekitar **1–3 menit** sampai ikonnya berubah menjadi centang hijau (✅).
4. Klik judul workflow yang sudah centang hijau tersebut → gulir ke bawah ke bagian **Artifacts** → klik **`SmartPresensi-Universal-APK`**.
5. Ekstrak file `.zip` yang terunduh → di dalamnya ada file **`SmartPresensi-Universal.apk`** yang siap diinstal di HP Android mana pun!

---

## Cara Pakai APK Setelah Diinstal di HP
1. Kirim `SmartPresensi-Universal.apk` ke HP (atau bagikan di grup sekolah).
2. Buka file `.apk` di HP → izinkan *"Instal dari sumber tidak dikenal"* jika diminta → **Instal**.
3. Saat dibuka pertama kali, klik **Scan QR Code Portal Sekolah** lalu arahkan ke QR Code **Portal Utama** dari web sekolah (atau tempel link Portal secara manual).
4. Link tersimpan permanen — selanjutnya setiap kali ikon aplikasi dibuka, halaman Portal langsung tampil penuh seperti aplikasi mobile tanpa expired selamanya.
5. Jika suatu saat ingin mengganti link ke sekolah lain, tekan tombol **Back** di halaman utama Portal → pilih **Ganti Link**.

---

## Catatan Penting (Opsi Khusus 1 Sekolah)
Jika Anda ingin membuat APK yang **langsung terbuka tanpa layar setup QR/Link**, buka file:
`app/src/main/java/id/sch/smartpresensi/portal/MainActivity.kt`
lalu isi bagian:
```kotlin
private const val DEFAULT_PORTAL_URL = "https://script.google.com/macros/s/ID_DEPLOY_ANDA/exec?page=portal"
```
sebelum mengunggah ke GitHub.
