package com.awan.sektor.ui

import com.awan.sektor.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class HelpTopic(val shortLabel: String) {
    ISO_DD("ISO / DD"),
    WINDOWS_ISO("ISO Windows"),
    VENTOY("Ventoy"),
    FORMAT("Format & Wipe"),
    FILE_MANAGER("File Manager"),
    BOOT_PC("Boot dari PC"),
    USB_TIPS("Tips & USB")
}

private data class HelpOption(
    val title: String,
    val description: String
)

private data class HelpFaq(
    val question: String,
    val answer: String
)

private data class HelpGuide(
    val title: String,
    val summary: String,
    val subtitleNote: String? = null,
    val tokenNote: String? = null,
    val steps: List<String> = emptyList(),
    val important: List<String> = emptyList(),
    val options: List<HelpOption> = emptyList(),
    val faqs: List<HelpFaq> = emptyList(),
    val showBootGuide: Boolean = false
)

private val BOOT_PC_FAQS = listOf(
    HelpFaq(
        question = "Apa itu BIOS (Legacy) dan UEFI?",
        answer = "Keduanya adalah firmware yang menyalakan PC sebelum sistem operasi berjalan. BIOS (Legacy) adalah sistem lama yang memakai MBR, sedangkan UEFI adalah standar modern yang lebih cepat, mendukung drive di atas 2 TB (GPT), dan memiliki fitur Secure Boot."
    ),
    HelpFaq(
        question = "Bagaimana cara mengetahui mana yang dipakai PC saya?",
        answer = "Hampir semua laptop dan PC keluaran 2012 ke atas memakai UEFI (banyak yang masih menyediakan mode Legacy/CSM). Di Windows, tekan Win+R, ketik msinfo32, lalu cek baris \"BIOS Mode\". Di Linux, cek apakah folder /sys/firmware/efi ada."
    ),
    HelpFaq(
        question = "Saat pertama kali menyala muncul layar biru tentang kunci.",
        answer = "Itu adalah layar MOKManager untuk mendaftarkan kunci Secure Boot (misalnya saat memakai Ventoy dengan Secure Boot aktif). Pilih \"Enroll key from disk\" → \"VTOYEFI\" → \"ENROLL_THIS_KEY_IN_MOKMANAGER.cer\" → \"Continue\" → \"Yes\" → \"Reboot\". Cukup dilakukan sekali per PC."
    ),
    HelpFaq(
        question = "Bagaimana cara menyalakan PC dari drive USB?",
        answer = "Matikan PC (atau pilih Restart), colokkan drive USB langsung ke port PC, lalu tekan tombol Boot Menu berulang kali segera setelah logo muncul. Tombol umum: Lenovo / ThinkPad (F12), Dell (F12), Acer (F12), Gigabyte (F12), MSI (F11), HP (F9 atau Esc), ASUS (F8 atau Esc). Pilih nama USB Anda (yang berawalan \"UEFI:\" untuk mode UEFI)."
    ),
    HelpFaq(
        question = "Tidak ada menu boot, atau drive tidak ada di daftar.",
        answer = "Coba colokkan USB ke port lain (hindari hub/extension). Masuk ke BIOS/UEFI (biasanya F2, Del, atau Esc), pastikan \"USB Boot\" aktif dan \"Fast Boot\" nonaktif. Untuk ISO Windows atau GPT, pastikan mode boot UEFI aktif. Pada laptop Windows, gunakan \"Restart\" (bukan Shut down) agar Fast Startup tidak melewati pengecekan USB."
    ),
    HelpFaq(
        question = "PC tetap tidak menyala dari drive.",
        answer = "Pastikan ISO Linux ditulis dengan DD Mode (bukan Windows mode) dan ISO Windows ditulis dengan Mode ISO Windows atau Ventoy. Coba matikan Secure Boot sementara di BIOS/UEFI, atau periksa hash SHA-256 file ISO untuk memastikan unduhan tidak rusak."
    ),
    HelpFaq(
        question = "Bagaimana cara menyalakan Mac dari drive?",
        answer = "Untuk Mac berbasis Intel: colokkan USB, nyalakan sambil menahan tombol Option (⌥), lalu pilih \"EFI Boot\". Untuk Mac Apple Silicon (M1/M2/M3/M4): tidak mendukung boot installer Windows/Linux x86; hanya citra khusus ARM64 yang kompatibel."
    )
)

private fun guideFor(topic: HelpTopic): HelpGuide = when (topic) {
    HelpTopic.ISO_DD -> HelpGuide(
        title = "ISO / DD Mode",
        summary = "Menulis citra ISO Linux hybrid (Ubuntu, Arch, CachyOS, Debian, Alpine) atau file .img mentah langsung sektor demi sektor ke drive USB.",
        steps = listOf(
            "Pilih \"Disk atau citra ISO (DD)\" pada Pilihan Boot, lalu ketuk Pilih File ISO / IMG.",
            "(Opsional) Ketuk Cek Checksum untuk memverifikasi hash MD5 & SHA-256 file.",
            "(Opsional) Aktifkan Partisi Persisten (ext4), atur ukuran, lalu pilih preset distro.",
            "Pilih mode verifikasi (4 MB direkomendasikan) lalu ketuk Flash ke USB (DD Mode).",
            "Setelah selesai, nyalakan PC dari drive (lihat bagian \"Menyalakan PC dari USB\" di bawah)."
        ),
        important = listOf(
            "DD Mode menghapus seluruh isi drive secara permanen.",
            "Jangan cabut drive selama proses berjalan; tunggu hingga selesai atau tekan Batalkan.",
            "ISO Windows standar (UDF non-hybrid) tidak dapat boot via DD Mode. Gunakan mode ISO Windows 10 / 11 atau tab Ventoy.",
            "Drive dengan ukuran sektor 4096 byte tidak didukung (membutuhkan 512 byte)."
        ),
        options = listOf(
            HelpOption(
                "Cek Checksum",
                "Menghitung hash MD5 dan SHA-256 file ISO secara lokal untuk memastikan file tidak korup sebelum ditulis ke USB."
            ),
            HelpOption(
                "Partisi Persisten (ext4)",
                "Membuat partisi ext4 tambahan di sisa ruang drive untuk menyimpan perubahan selama sesi Live Linux. Preset Ubuntu/Mint memakai label \"writable\"; Debian/Kali memakai \"persistence\" dan otomatis membuat file /persistence.conf berisi \"/ union\"."
            ),
            HelpOption(
                "Verifikasi Setelah Tulis",
                "Membaca ulang data di USB untuk memastikan hasil tulis cocok dengan ISO. \"4 MB\" cepat dan cukup memverifikasi area boot; \"Full\" mengecek seluruh image."
            ),
            HelpOption(
                "Mode kecepatan-tinggi (256 KB)",
                "Memakai buffer transfer USB 128 KB / 256 KB agar lebih cepat. Otomatis turun ke mode standar (64 KB) jika controller menolak."
            )
        ),
        faqs = listOf(
            HelpFaq(
                "Mengapa kapasitas flashdisk terlihat kecil setelah DD Mode?",
                "Normal. DD Mode menimpa tabel partisi dengan ukuran persis citra ISO, sehingga sisa ruang tidak teralokasi. Untuk mengembalikan kapasitas penuh, jalankan Format Cepat di tab Format."
            ),
            HelpFaq(
                "Mengapa persistensi tidak otomatis aktif saat boot Live Linux?",
                "Karena isi ISO hybrid bersifat read-only. Persistensi hanya aktif otomatis jika ISO menyediakan menu boot khusus (mis. \"Live system with USB persistence\"), atau Anda perlu menambahkan parameter boot (seperti persistent / cow_label=...) secara manual di GRUB."
            )
        ),
        showBootGuide = true
    )

    HelpTopic.WINDOWS_ISO -> HelpGuide(
        title = "ISO Windows 10 / 11",
        summary = "Mengekstrak ISO Windows resmi (UDF / ISO9660) langsung ke partisi NTFS dengan dukungan install.wim > 4 GB, ditambah bootloader UEFI:NTFS dan opsi autounattend.xml.",
        subtitleNote = "Ekstraksi mengalir langsung dari penyimpanan HP ke USB tanpa memakan ruang sementara di HP.",
        steps = listOf(
            "Pilih \"ISO Windows 10 / 11 (UEFI:NTFS)\" lalu pilih file ISO Windows.",
            "Atur label volume NTFS (maks. 32 karakter) dan tabel partisi (GPT direkomendasikan).",
            "Centang kustomisasi Windows yang diinginkan (atau kosongkan semua untuk instalasi standar).",
            "Ketuk Buat USB Windows (NTFS + UEFI) dan tunggu hingga selesai.",
            "Nyalakan PC melalui menu boot UEFI (lihat \"Menyalakan PC dari USB\" di bawah)."
        ),
        important = listOf(
            "Proses ini menghapus seluruh isi drive secara permanen.",
            "Mendukung boot UEFI (GPT maupun MBR) melalui UEFI:NTFS. Untuk PC Legacy BIOS murni tanpa UEFI, gunakan tab Ventoy.",
            "Drive dengan ukuran sektor 4096 byte tidak didukung.",
            "Untuk ISO 4–6 GB, atur Penghemat Baterai aplikasi ke \"Tidak ada pembatasan\" agar proses tidak dihentikan saat layar mati."
        ),
        options = listOf(
            HelpOption(
                "Tabel Partisi",
                "GPT (bawaan) direkomendasikan untuk hampir semua PC UEFI modern dan mendukung drive di atas 2 TB. MBR juga tersedia untuk boot UEFI via partisi UEFI:NTFS."
            ),
            HelpOption(
                "Hapus syarat RAM, Secure Boot & TPM 2.0",
                "Menambahkan kunci registri LabConfig (BypassTPMCheck, BypassSecureBootCheck, BypassRAMCheck, dll.) ke autounattend.xml untuk Windows 11."
            ),
            HelpOption(
                "Lewati wajib akun Microsoft (BypassNRO)",
                "Mengaktifkan OOBE\\BypassNRO dan menyembunyikan layar login online agar Anda bisa langsung membuat akun lokal tanpa internet."
            ),
            HelpOption(
                "Nonaktifkan enkripsi otomatis BitLocker",
                "Menambahkan PreventDeviceEncryption agar Windows tidak otomatis mengenkripsi drive sistem setelah instalasi."
            ),
            HelpOption(
                "Nonaktifkan telemetri & akun lokal",
                "Mengatur ProtectYourPC=3 / AllowTelemetry=0 untuk melewati pertanyaan privasi. Jika nama akun lokal diisi, akun Administrator tanpa kata sandi akan dibuat otomatis."
            )
        ),
        faqs = listOf(
            HelpFaq(
                "Mengapa hitungan file berhenti lama di install.wim?",
                "Normal. File sources/install.wim berukuran lebih dari 4 GB, sehingga jumlah file tidak bertambah sementara angka progres MB terus naik sampai file selesai ditulis."
            ),
            HelpFaq(
                "Apakah autounattend.xml tetap dibuat jika semua opsi dimatikan?",
                "Tidak. Jika seluruh kotak centang dimatikan dan kolom akun lokal kosong, hanya file asli dari ISO Windows yang diekstrak."
            )
        ),
        showBootGuide = true
    )

    HelpTopic.VENTOY -> HelpGuide(
        title = "Ventoy",
        summary = "Menginstal Ventoy di drive USB. Setelah itu Anda cukup menyalin file ISO ke drive dan memilih salah satunya dari menu saat PC menyala: satu drive, banyak sistem.",
        steps = listOf(
            "Biarkan opsi apa adanya (atau ubah) lalu ketuk Instal.",
            "Tunggu sampai \"Ventoy Dalam Perangkat\" menampilkan versinya.",
            "Tambahkan file ISO lewat tab File (ketuk Buka Partisi ISO) atau unduh langsung lewat tombol Unduh ISO ke USB (Internet).",
            "Nyalakan PC dari drive dan pilih sistem dari menu (lihat \"Menyalakan PC dari USB\" di bawah)."
        ),
        important = listOf(
            "Instal dan Bersihkan menghapus seluruh isi drive; Perbarui mempertahankan semua file ISO Anda.",
            "Opsi bertanda bintang (*) hanya dipakai saat Instal baru.",
            "Jangan cabut drive selama proses berjalan.",
            "Drive dengan sektor 4096 byte tidak didukung."
        ),
        options = listOf(
            HelpOption(
                "Tabel Partisi (*)",
                "MBR bisa menyala di PC BIOS (Legacy) maupun UEFI. Drive di atas 2 TB wajib memakai GPT. Opsi bertanda * hanya dipakai oleh Instal."
            ),
            HelpOption(
                "Sistem File (*)",
                "Format partisi utama tempat menyimpan file ISO. exFAT (bawaan) dan NTFS mendukung file > 4 GB; FAT32 tidak dapat menyimpan file berukuran 4 GB atau lebih."
            ),
            HelpOption(
                "Dukungan Secure Boot",
                "Aktif secara bawaan. Memungkinkan drive menyala di PC yang Secure Boot-nya aktif; saat pertama kali boot, Anda akan diminta sekali mendaftarkan kunci Ventoy (MOKManager)."
            ),
            HelpOption(
                "Perbarui",
                "Memasang versi Ventoy dari paket aplikasi ke drive yang sudah berisi Ventoy tanpa menghapus file ISO di partisi utama."
            ),
            HelpOption(
                "Bersihkan",
                "Menghapus bootloader Ventoy dan mengosongkan tabel partisi. Setelah dibersihkan, format ulang drive di tab Format agar terbaca kembali oleh OS."
            ),
            HelpOption(
                "Unduh ISO ke USB (Internet)",
                "Mengunduh file ISO langsung ke partisi Ventoy lewat URL langsung, katalog situs resmi, atau browser mini tanpa memakan penyimpanan HP. Mendukung retry & resume otomatis."
            ),
            HelpOption(
                "Persistence Wizard (.dat)",
                "Membuat file citra persistensi ext4 (.dat) di folder /persistence/ dengan preset distro (Ubuntu, Debian/Kali + /persistence.conf, MX Linux, atau kustom) dan otomatis menautkannya ke ISO di /ventoy/ventoy.json tanpa menghapus konfigurasi lain. Memformat menggunakan cache sparse 4 KB sehingga hemat memori HP; pada FAT32 ukuran maksimal 4095 MB."
            ),
            HelpOption(
                "Config Hub (Konfigurasi)",
                "Membaca dan mengedit /ventoy/ventoy.json secara non-destruktif tanpa menghapus tautan persistensi maupun kunci kustom lain. Mencakup tab Kontrol (bypass Win11, remount Linux, timeout, folder pencarian, ISO default, keyboard, TreeView), Menu (alias nama ISO, tip, sembunyikan file, auto-memdisk), dan editor JSON langsung dengan validasi."
            ),
            HelpOption(
                "Theme Manager (GRUB2)",
                "Mengelola tema boot Ventoy di /ventoy/themes/. Pasang preset ringan bawaan (Sektor Dark, Nordic Slate, Terminal Classic), impor arsip tema GRUB2 (.zip, .tar.gz, .tgz, .tar) dengan deteksi otomatis file theme.txt & font .pf2, atur resolusi gfxmode/mode tampilan, ganti wallpaper (PNG/JPG), atau hapus tema."
            ),
            HelpOption(
                "Kelola /ventoy / Buka Partisi ISO",
                "Membuka langsung folder /ventoy atau root partisi utama Ventoy di tab File Manager."
            )
        ),
        faqs = listOf(
            HelpFaq(
                "Bisakah saya menambah ISO lagi nanti?",
                "Bisa, kapan saja. Anda tidak perlu menginstal ulang Ventoy. Cukup salin file ISO baru ke partisi Ventoy lewat tab File atau komputer."
            ),
            HelpFaq(
                "Mengapa tombol Perbarui atau Kelola /ventoy tidak aktif?",
                "Drive yang tercolok belum terdeteksi memiliki instalasi Ventoy (partisi VTOYEFI tidak ditemukan), atau izin USB belum diberikan. Ketuk ikon Refresh pada kartu Perangkat USB OTG untuk memindai ulang."
            )
        ),
        showBootGuide = true
    )

    HelpTopic.FORMAT -> HelpGuide(
        title = "Format & Wipe",
        summary = "Memformat ulang drive USB ke exFAT, FAT32, NTFS, atau ext4 dengan tabel partisi MBR/GPT, atau menghapus struktur partisi lama dengan Wipe 1 MB.",
        steps = listOf(
            "Pilih Format Cepat (atau Wipe 1 MB untuk membersihkan sisa partisi DD Mode).",
            "Isi label volume sesuai batas sistem file yang dipilih.",
            "Pilih Tabel Partisi, Sistem File, dan Ukuran Cluster/Blok (Otomatis direkomendasikan).",
            "Ketuk Format Drive dan tunggu hingga selesai."
        ),
        important = listOf(
            "Format dan Wipe menghapus seluruh isi drive secara permanen.",
            "File manager bawaan Android dan Windows umumnya tidak dapat membuka partisi ext4 (dan sebagian Android tidak membuka NTFS). Abaikan notifikasi \"Ketuk untuk menyiapkan\" jika sistem meminta format ulang.",
            "Drive dengan sektor 4096 byte tidak didukung."
        ),
        options = listOf(
            HelpOption(
                "Format Cepat",
                "Membuat tabel partisi baru (MBR atau GPT) dan menulis struktur filesystem kosong dengan cepat."
            ),
            HelpOption(
                "Wipe 1 MB",
                "Menghapus 1 MB awal (MBR/GPT) dan 33 sektor akhir (backup GPT) tanpa membuat partisi baru. Berguna untuk membersihkan sisa struktur hybrid ISO."
            ),
            HelpOption(
                "Label Volume",
                "Batas panjang karakter mengikuti spesifikasi filesystem: FAT32 & exFAT maks. 11, ext4 maks. 16, dan NTFS maks. 32 karakter."
            ),
            HelpOption(
                "exFAT / FAT32 / NTFS / ext4",
                "exFAT (bawaan) cocok untuk file > 4 GB lintas OS. FAT32 paling kompatibel tapi maks. 4 GB per file. NTFS ideal untuk Windows. ext4 untuk Linux dan partisi persisten."
            ),
            HelpOption(
                "Sejajarkan partisi 4K (offset 1 MB)",
                "Menempatkan awal partisi di LBA 2048 (1 MB) agar sejajar dengan blok erase flashdisk/microSD untuk performa lebih optimal."
            )
        ),
        faqs = listOf(
            HelpFaq(
                "Bagaimana cara membuka partisi ext4 atau NTFS di HP saya?",
                "Jangan tekan \"Format\" pada notifikasi sistem Android. Buka tab File di aplikasi ini — aplikasi mengakses USB langsung tanpa melewati vold sistem."
            )
        ),
        showBootGuide = false
    )

    HelpTopic.FILE_MANAGER -> HelpGuide(
        title = "File Manager USB",
        summary = "Membuka dan mengelola isi partisi FAT32, exFAT, NTFS, dan ext4 langsung dari HP tanpa root, melewati pembatasan sistem penyimpanan Android.",
        subtitleNote = "Proses salin dan ekspor file berjalan di latar belakang dengan wake lock, aman untuk file ISO > 4 GB.",
        steps = listOf(
            "Colokkan drive USB lalu pilih partisi pada dropdown Partisi Aktif.",
            "Ketuk folder untuk masuk, atau ketuk file untuk langsung membukanya di aplikasi lain tanpa menyalin ke HP.",
            "Ketuk Salin HP → USB untuk menyalin file, Unduh dari Internet, atau Folder Baru untuk membuat direktori.",
            "Ketuk menu titik tiga (⋮) di samping item untuk Buka, Pindah, Salin, Ganti nama, Ekspor ke HP, atau Hapus.",
            "Saat memilih Pindah atau Salin, buka folder tujuan lalu ketuk Tempel di sini pada banner yang muncul.",
            "Tekan lama item (atau ketuk Pilih) untuk memindah, menyalin, atau menghapus banyak file/folder sekaligus."
        ),
        important = listOf(
            "Penghapusan file dan folder bersifat permanen (tidak masuk tempat sampah).",
            "Jangan cabut drive saat penyalinan berlangsung; gunakan tombol Batalkan di kartu progres jika ingin menghentikan.",
            "Jika partisi ext4 kotor akibat cabut paksa di Linux (needs_recovery), operasi tulis ditolak demi keamanan data. Jalankan e2fsck di Linux terlebih dahulu."
        ),
        options = listOf(
            HelpOption(
                "Salin HP → USB",
                "Memilih satu atau banyak file dari penyimpanan HP dan menyalinnya dalam satu sesi USB dengan progres gabungan, kecepatan MB/s, dan ETA."
            ),
            HelpOption(
                "Unduh dari Internet",
                "Tempel tautan langsung atau pilih situs ISO resmi di browser mini. File ditulis streaming langsung ke folder aktif di USB (tanpa lewat memori HP), lengkap dengan retry & resume otomatis jika server mendukung Range."
            ),
            HelpOption(
                "Pindah & Salin (Internal USB)",
                "Pindah memindahkan file atau folder antar-folder secara instan tanpa menyalin ulang data. Salin menggandakan file/folder di dalam partisi USB yang sama tanpa memakan memori HP (nama otomatis diberi akhiran (1) jika bentrok)."
            ),
            HelpOption(
                "Buka langsung di aplikasi lain",
                "Ketuk file (gambar, PDF, teks, video, dsb.) untuk streaming langsung ke aplikasi eksternal tanpa menyalin file ke penyimpanan internal HP. Tidak tersedia saat operasi USB lain sedang berjalan."
            ),
            HelpOption(
                "Ekspor ke HP",
                "Menyalin file dari partisi USB (termasuk dari ext4 atau NTFS) ke folder penyimpanan HP melalui pemilih dokumen."
            ),
            HelpOption(
                "Mode kecepatan-tinggi (256 KB)",
                "Menaikkan ukuran buffer USB untuk transfer lebih cepat. Otomatis turun ke mode standar jika controller menolak."
            ),
            HelpOption(
                "Pilih (Mode massal)",
                "Menandai beberapa file atau folder sekaligus (bisa juga dengan tekan lama pada baris) untuk dihapus dalam satu kali konfirmasi."
            )
        ),
        faqs = listOf(
            HelpFaq(
                "Apakah bisa menyalin file ISO > 4 GB?",
                "Bisa pada partisi exFAT, NTFS, dan ext4 karena transfer mengalir langsung (streaming) tanpa menyalin ke memori internal. Pada FAT32, batas spesifikasi filesystem adalah 4 GB kurang 1 byte."
            ),
            HelpFaq(
                "Mengapa kecepatan tulis berbeda-beda antar flashdisk/microSD?",
                "Kecepatan sangat dipengaruhi batas fisik chip memori, card reader/OTG, dan port USB (2.0 vs 3.x). Aplikasi sudah memakai write-back cache 256 KB agar tulis blok kecil tetap efisien."
            )
        ),
        showBootGuide = false
    )

    HelpTopic.BOOT_PC -> HelpGuide(
        title = "Menyalakan PC dari USB",
        summary = "Panduan membuka menu Boot sementara, mengenal BIOS/UEFI, menangani layar kunci Secure Boot, dan mengatasi drive USB yang tidak muncul.",
        showBootGuide = true
    )

    HelpTopic.USB_TIPS -> HelpGuide(
        title = "Tips & Kecepatan USB",
        summary = "Aplikasi ini mengakses drive USB secara langsung lewat protokol SCSI Bulk-Only Transport (BOT) dengan write-back cache 256 KB di memori.",
        steps = listOf(
            "Aktifkan Mode kecepatan-tinggi (256 KB) jika drive mendukung; aplikasi otomatis turun ke mode standar (64 KB) jika controller menolak.",
            "Untuk proses > 4 GB, atur Penghemat Baterai aplikasi ke \"Tidak ada pembatasan\" agar sistem tidak menghentikan proses saat layar mati.",
            "Selalu tunggu hingga status \"Selesai\" dan ketuk Keluarkan sebelum mencabut USB agar metadata filesystem tersimpan utuh."
        ),
        important = listOf(
            "Adapter yang hanya mendukung UASP (tanpa fallback BOT 0x50) belum didukung.",
            "Drive dengan ukuran sektor 4096 byte tidak didukung."
        ),
        faqs = listOf(
            HelpFaq(
                "Apa arti peringatan SYNCHRONIZE CACHE di Live Log?",
                "Sebagian card reader atau flashdisk murah tidak mendukung perintah SCSI SYNCHRONIZE CACHE (10). Aplikasi otomatis mengabaikannya untuk sisa sesi tersebut — aman dan normal."
            ),
            HelpFaq(
                "Bagaimana cara membagikan log jika terjadi error?",
                "Ketuk panel Live Log di bagian bawah layar (otomatis terbuka saat error), lalu tekan Copy untuk menyalin seluruh isi log."
            )
        ),
        showBootGuide = false
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextualHelpSheet(
    topic: HelpTopic,
    onSelectTopic: (HelpTopic) -> Unit,
    onDismiss: () -> Unit
) {
    val glass = LocalSektorGlass.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()

    LaunchedEffect(topic) {
        scrollState.scrollTo(0)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                AnimatedContent(
                    targetState = topic,
                    transitionSpec = { fadeIn(tween(160)).togetherWith(fadeOut(tween(120))) },
                    label = "helpGuideContent"
                ) { current ->
                    val guide = guideFor(current)
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        // 1. Header: circular info badge + title
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(glass.innerSurface)
                                    .border(1.dp, glass.divider, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Text(
                                text = guide.title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        // 2. Summary & optional secondary/token notes
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = guide.summary,
                                style = MaterialTheme.typography.bodyLarge,
                                lineHeight = 23.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            guide.tokenNote?.let { note ->
                                Text(
                                    text = note,
                                    style = MaterialTheme.typography.bodyMedium,
                                    lineHeight = 20.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            guide.subtitleNote?.let { note ->
                                Text(
                                    text = note,
                                    style = MaterialTheme.typography.bodyMedium,
                                    lineHeight = 20.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // 3. Cara menggunakannya (numbered steps card)
                        if (guide.steps.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HelpSectionTitle(stringResource(R.string.help_sec_how_to))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = glass.innerSurface,
                                    border = BorderStroke(1.dp, glass.divider)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        guide.steps.forEachIndexed { idx, step ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(26.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = "${idx + 1}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                                Text(
                                                    text = step,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    lineHeight = 20.sp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Penting (amber-bordered warning card)
                        if (guide.important.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HelpSectionTitle(stringResource(R.string.help_sec_important))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = glass.statusWarningBg,
                                    border = BorderStroke(1.dp, glass.statusWarning.copy(alpha = 0.7f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        guide.important.forEach { warn ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Warning,
                                                    contentDescription = null,
                                                    tint = glass.statusWarning,
                                                    modifier = Modifier
                                                        .padding(top = 1.dp)
                                                        .size(18.dp)
                                                )
                                                Text(
                                                    text = warn,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    lineHeight = 20.sp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 5. Tombol dan opsi
                        if (guide.options.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HelpSectionTitle(stringResource(R.string.help_sec_options))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = glass.innerSurface,
                                    border = BorderStroke(1.dp, glass.divider)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        guide.options.forEach { opt ->
                                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(
                                                    text = opt.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = opt.description,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    lineHeight = 19.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 6. Pertanyaan umum (expandable accordion)
                        if (guide.faqs.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HelpSectionTitle(stringResource(R.string.help_sec_faq))
                                HelpAccordionCard(
                                    key = "${current.name}_faq",
                                    items = guide.faqs
                                )
                            }
                        }

                        // 7. Menyalakan PC dari USB (inline expandable accordion)
                        if (guide.showBootGuide) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (current != HelpTopic.BOOT_PC) {
                                    HelpSectionTitle(stringResource(R.string.help_sec_boot_pc))
                                }
                                HelpAccordionCard(
                                    key = "${current.name}_boot",
                                    items = BOOT_PC_FAQS
                                )
                            }
                        }
                    }
                }

                // 8. Quick topic switcher across all guides
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.help_other_topics),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HelpTopic.entries.forEach { item ->
                            val selected = item == topic
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else glass.innerSurface,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else glass.divider
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { onSelectTopic(item) }
                            ) {
                                Text(
                                    text = item.localizedLabel(),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }

            // 9. Sticky bottom "MENGERTI" button
            HorizontalDivider(color = glass.divider)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Surface(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, glass.divider)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.help_got_it),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HelpSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun HelpAccordionCard(
    key: String,
    items: List<HelpFaq>
) {
    val glass = LocalSektorGlass.current
    var expandedIndices by remember(key) { mutableStateOf<Set<Int>>(emptySet()) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = glass.innerSurface,
        border = BorderStroke(1.dp, glass.divider)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            items.forEachIndexed { idx, item ->
                val expanded = idx in expandedIndices
                val rotation by animateFloatAsState(
                    targetValue = if (expanded) 180f else 0f,
                    animationSpec = tween(180),
                    label = "faqChevron"
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            expandedIndices = if (expanded) {
                                expandedIndices - idx
                            } else {
                                expandedIndices + idx
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 13.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = item.question,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = if (expanded) "Tutup" else "Buka",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(20.dp)
                                .rotate(rotation)
                        )
                    }
                    AnimatedVisibility(
                        visible = expanded,
                        enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                        exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
                    ) {
                        Text(
                            text = item.answer,
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 19.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp, end = 24.dp)
                        )
                    }
                }
                if (idx < items.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        color = glass.divider
                    )
                }
            }
        }
    }
}
