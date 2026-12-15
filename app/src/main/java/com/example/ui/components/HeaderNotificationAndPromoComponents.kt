package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.NotificationSeverity
import com.example.ui.theme.DangerRed
import com.example.ui.theme.DangerRedContainer
import com.example.ui.theme.OnDangerRedContainer
import com.example.ui.theme.OnSuccessGreenContainer
import com.example.ui.theme.OnWarningAmberContainer
import com.example.ui.theme.PrimaryBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SlateTextPrimary
import com.example.ui.theme.SlateTextSecondary
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenContainer
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberContainer

fun decodeImageDataUriToAndroidBitmap(raw: String): Bitmap? {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("data:image", ignoreCase = true)) return null
    val commaIdx = trimmed.indexOf(',')
    if (commaIdx <= 0 || commaIdx >= trimmed.length - 1) return null
    return runCatching {
        val base64Payload = trimmed.substring(commaIdx + 1)
            .replace("\n", "")
            .replace("\r", "")
            .trim()
        val bytes = Base64.decode(base64Payload, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}

fun decodeImageDataUriBitmap(raw: String): ImageBitmap? =
    decodeImageDataUriToAndroidBitmap(raw)?.asImageBitmap()

@Composable
fun WelcomeTopPopupBanner(
    message: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    applyStatusBarsPadding: Boolean = true
) {
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = slideInVertically(tween(260)) { -it } + fadeIn(tween(220)),
        exit = slideOutVertically(tween(220)) { -it } + fadeOut(tween(180)),
        modifier = modifier
    ) {
        if (!message.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (applyStatusBarsPadding) Modifier.statusBarsPadding() else Modifier)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Surface(
                    color = PureWhite,
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, PrimaryBlue.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                        .testTag("welcome_top_popup_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = SuccessGreenContainer,
                            shape = CircleShape,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Berhasil Masuk",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = PrimaryBlue
                            )
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = SlateTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("welcome_top_popup_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Tutup Ucapan Selamat Datang",
                                tint = SlateTextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

fun classifySnackbarNotificationSeverity(message: String): NotificationSeverity {
    val lower = message.lowercase()
    return when {
        "kurang" in lower ||
            "gagal" in lower ||
            "salah" in lower ||
            "tidak valid" in lower ||
            "tidak sesuai" in lower ||
            "tidak mencukupi" in lower ||
            "tidak ditemukan" in lower ||
            "tidak dapat" in lower ||
            "tidak bisa" in lower ||
            "wajib" in lower ||
            "error" in lower ||
            "ditolak" in lower ||
            "habis" in lower ||
            "diblokir" in lower ||
            "blokir" in lower ||
            "sudah dipakai" in lower ||
            "sudah terdaftar" in lower ||
            "404" in lower ||
            "html" in lower -> NotificationSeverity.ERROR
        "peringatan" in lower ||
            "antrean" in lower ||
            "offline" in lower ||
            "belum" in lower ||
            "menipis" in lower -> NotificationSeverity.WARNING
        "berhasil" in lower ||
            "tersimpan" in lower ||
            "disalin" in lower ||
            "selesai" in lower ||
            "lunas" in lower ||
            "diaktifkan" in lower ||
            "sukses" in lower ||
            "server hosting ok" in lower -> NotificationSeverity.SUCCESS
        else -> NotificationSeverity.INFO
    }
}

private data class SnackbarVisualStyle(
    val containerColor: Color,
    val accentColor: Color,
    val textColor: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String
)

@Composable
fun TopNotificationSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    applyStatusBarsPadding: Boolean = false
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier
            .fillMaxWidth()
            .then(if (applyStatusBarsPadding) Modifier.statusBarsPadding() else Modifier)
    ) { data ->
        val severity = classifySnackbarNotificationSeverity(data.visuals.message)
        val style = when (severity) {
            NotificationSeverity.ERROR -> SnackbarVisualStyle(
                containerColor = DangerRedContainer,
                accentColor = DangerRed,
                textColor = OnDangerRedContainer,
                icon = Icons.Default.ErrorOutline,
                title = "Perhatian"
            )
            NotificationSeverity.WARNING -> SnackbarVisualStyle(
                containerColor = WarningAmberContainer,
                accentColor = WarningAmber,
                textColor = OnWarningAmberContainer,
                icon = Icons.Default.WarningAmber,
                title = "Peringatan"
            )
            NotificationSeverity.SUCCESS -> SnackbarVisualStyle(
                containerColor = SuccessGreenContainer,
                accentColor = SuccessGreen,
                textColor = OnSuccessGreenContainer,
                icon = Icons.Default.CheckCircle,
                title = "Berhasil"
            )
            NotificationSeverity.INFO -> SnackbarVisualStyle(
                containerColor = PureWhite,
                accentColor = PrimaryBlue,
                textColor = SlateTextPrimary,
                icon = Icons.Default.Info,
                title = "Informasi"
            )
        }
        val bg = style.containerColor
        val accent = style.accentColor
        val msgColor = style.textColor
        val vec = style.icon
        val label = style.title

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                color = bg,
                shape = RoundedCornerShape(16.dp),
                shadowElevation = 8.dp,
                border = BorderStroke(1.2.dp, accent.copy(alpha = 0.5f)),
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .testTag("top_snackbar_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = accent.copy(alpha = 0.14f),
                        shape = CircleShape,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = vec,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                        Text(
                            text = data.visuals.message,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = msgColor,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("top_snackbar_message_text")
                        )
                    }
                    IconButton(
                        onClick = { data.dismiss() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("top_snackbar_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Tutup Notifikasi",
                            tint = msgColor.copy(alpha = 0.78f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
