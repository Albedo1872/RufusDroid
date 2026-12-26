# RufusDroid (MVP 1)

Non-root Android USB image flasher (**DD Mode**) built with Kotlin, Jetpack Compose (Material 3), and a pure-Kotlin SCSI over USB Bulk-Only Transport (BOT) driver.

## Fitur MVP 1
- **Non-Root murni**: memakai Android `UsbManager` API + SCSI BOT (`INQUIRY`, `TEST UNIT READY`, `REQUEST SENSE`, `READ CAPACITY (10)`, `READ (10)`, `WRITE (10)`, `SYNCHRONIZE CACHE (10)`).
- **Deteksi UASP**: otomatis memilih interface BOT (`0x50`) jika drive mendukung keduanya, dan menandai drive UASP-only (`0x62`).
- **Pembacaan ISO 64-bit**: memakai SAF `ParcelFileDescriptor` + `FileChannel` (mendukung file > 4 GB).
- **Aman di background**: berjalan di `ForegroundService` (`connectedDevice`) dengan `PARTIAL_WAKE_LOCK`.
- **Verifikasi opsional**: membaca ulang dan mencocokkan 4 MB pertama setelah penulisan & `SYNCHRONIZE CACHE`.
- **Live Log**: menampilkan respons SCSI *real-time* lengkap dengan tombol **Copy** untuk debugging.
- **Unit Test JVM**: mencakup `ScsiProtocolTest` dan `DdFlasherTest` menggunakan `FileMockBlockDevice` (tanpa flashdisk fisik).

## Cara Build APK (Tanpa Android Studio)
1. Ekstrak ZIP ini lalu *push* ke repositori GitHub baru.
2. Buka tab **Actions** → workflow **Build & Test RufusDroid** akan otomatis menjalankan unit test dan meng-compile `app-debug.apk`.
3. Unduh artifact `rufusdroid-debug-apk` dan install di HP.

## Cara Build Lokal (Antigravity / Laptop / Termux)
Pastikan JDK 17 dan Android SDK sudah terpasang, lalu jalankan:
```bash
gradle wrapper --gradle-version 8.11.1
./gradlew testDebugUnitTest assembleDebug
```

## Catatan Testing
- Gunakan **flashdisk tumbal** dan ISO kecil dulu (misal Tiny Core Linux ~25 MB atau Alpine Linux ~200 MB).
- DD Mode cocok untuk **ISO Linux / Ventoy / `.img` mentah**. Untuk ISO Windows 10/11 (UDF + GPT/NTFS + `uefi-ntfs`), akan masuk di **Fase 2**.
