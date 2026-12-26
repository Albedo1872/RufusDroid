package com.rufusdroid.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun VentoyTab() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Ventoy Multiboot (Tahap 2B)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Slot ini siap diisi di update berikutnya setelah fondasi MBR/GPT dan formatter exFAT/FAT32 pada Tahap 2A terverifikasi.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Fitur yang akan masuk:\n" +
                    "• Deteksi versi Ventoy dalam paket & pada perangkat\n" +
                    "• Instal, Perbarui (tanpa hapus ISO), & Bersihkan\n" +
                    "• Tabel partisi MBR / GPT + partisi data exFAT / FAT32\n" +
                    "• Toggle dukungan Secure Boot\n" +
                    "• Generator ventoy.json (bypass Windows 11 TPM/RAM/NRO)",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
