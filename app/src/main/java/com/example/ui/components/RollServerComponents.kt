package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.RollServerState
import com.example.ui.theme.DangerRed
import com.example.ui.theme.DangerRedContainer
import com.example.ui.theme.OnBrandWhite
import com.example.ui.theme.OnSuccessGreenContainer
import com.example.ui.theme.OnWarningAmberContainer
import com.example.ui.theme.PrimaryBlue
import com.example.ui.theme.PrimaryBlueContainer
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SlateBackground
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateTextMuted
import com.example.ui.theme.SlateTextPrimary
import com.example.ui.theme.SlateTextSecondary
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenContainer
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberContainer

private val RollGoldLight = Color(0xFFFACC15)
private val RollGoldMid = Color(0xFFF59E0B)
private val RollGoldDark = Color(0xFFB45309)
private val RollInnerRing = Color(0xFFFEF08A)
private val RollNavyGlyph = Color(0xFF0F294A)

@Composable
fun RollBadgeLogo(
    size: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val diameter = this.size.minDimension
        val radius = diameter / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)

        // Metallic gold gradient coin background
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(RollGoldLight, RollGoldMid, RollGoldDark),
                start = Offset(0f, 0f),
                end = Offset(diameter, diameter)
            ),
            radius = radius,
            center = center
        )

        // Thin inner ring highlight
        drawCircle(
            color = RollInnerRing,
            radius = radius * 0.84f,
            center = center,
            style = Stroke(width = (diameter * 0.065f).coerceAtLeast(1f))
        )

        // Crisp geometric bold "R" glyph in #0F294A
        val strokeW = (diameter * 0.135f).coerceAtLeast(1.8f)
        val leftX = center.x - radius * 0.28f
        val topY = center.y - radius * 0.36f
        val bottomY = center.y + radius * 0.38f
        val midY = center.y + radius * 0.03f
        val rightEdge = center.x + radius * 0.28f

        val rPath = Path().apply {
            // Vertical stem
            moveTo(leftX, bottomY)
            lineTo(leftX, topY)
            // Top loop to right & back to middle
            lineTo(center.x + radius * 0.06f, topY)
            cubicTo(
                rightEdge + radius * 0.06f, topY,
                rightEdge + radius * 0.06f, midY,
                center.x + radius * 0.06f, midY
            )
            lineTo(leftX, midY)
            // Diagonal leg
            moveTo(center.x + radius * 0.03f, midY)
            lineTo(rightEdge, bottomY)
        }
        drawPath(
            path = rPath,
            color = RollNavyGlyph,
            style = Stroke(
                width = strokeW,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

fun openExternalRollStorefrontUrl(
    context: Context,
    url: String,
    onError: (String) -> Unit = {}
) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        onError("Tidak dapat membuka browser untuk URL $url")
    }
}

@Composable
fun TopBarRollBalanceChip(
    rollState: RollServerState,
    isSyncing: Boolean,
    onSyncClick: () -> Unit,
    onOpenAuthModal: (otpStep: Boolean) -> Unit,
    onLogoutRoll: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    val isLoggedIn = rollState.isLoggedIn()
    val isUnlimited = isLoggedIn && rollState.isUnlimitedValid()
    val isMaintenance = isLoggedIn && rollState.maintenanceMode
    val remaining = rollState.getEffectiveRemainingRolls()
    val outboxCount = rollState.outbox.size

    val chipBg = when {
        !isLoggedIn -> WarningAmberContainer
        isMaintenance -> WarningAmberContainer
        isUnlimited -> SuccessGreenContainer
        remaining <= 0 -> DangerRedContainer
        remaining <= 5 -> WarningAmberContainer
        else -> SlateBackground
    }
    val chipBorder = when {
        !isLoggedIn -> WarningAmber.copy(alpha = 0.55f)
        isMaintenance -> WarningAmber.copy(alpha = 0.75f)
        isUnlimited -> SuccessGreen.copy(alpha = 0.55f)
        remaining <= 0 -> DangerRed.copy(alpha = 0.55f)
        remaining <= 5 -> WarningAmber.copy(alpha = 0.55f)
        else -> SlateBorder
    }
    val chipTextColor = when {
        !isLoggedIn -> OnWarningAmberContainer
        isMaintenance -> OnWarningAmberContainer
        isUnlimited -> OnSuccessGreenContainer
        remaining <= 0 -> DangerRed
        remaining <= 5 -> OnWarningAmberContainer
        else -> SlateTextPrimary
    }

    val compactLabel = when {
        !isLoggedIn -> stringResource(R.string.roll_chip_login_short)
        isUnlimited -> stringResource(R.string.roll_chip_unlimited_short)
        else -> remaining.toString()
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button) { menuExpanded = true }
                .padding(vertical = 4.dp, horizontal = 2.dp)
                .testTag("topbar_roll_balance_chip"),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = chipBg,
                border = BorderStroke(1.dp, chipBorder),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    RollBadgeLogo(size = 18.dp)
                    if (isMaintenance) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = stringResource(R.string.roll_maintenance_banner, outboxCount),
                            tint = WarningAmber,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = compactLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = chipTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (outboxCount > 0) {
                        Surface(
                            color = WarningAmber,
                            shape = CircleShape
                        ) {
                            Text(
                                text = outboxCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = OnBrandWhite,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.roll_dropdown_cd),
                        tint = chipTextColor,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            containerColor = PureWhite,
            modifier = Modifier
                .widthIn(min = 276.dp, max = 330.dp)
                .testTag("roll_balance_dropdown")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RollBadgeLogo(size = 28.dp)
                        Column {
                            Text(
                                text = stringResource(R.string.roll_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = SlateTextPrimary
                            )
                            Text(
                                text = if (isLoggedIn) {
                                    if (rollState.isVerified) "Akun Terverifikasi" else "Belum Verifikasi OTP"
                                } else {
                                    "Belum Terhubung"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLoggedIn && rollState.isVerified) SuccessGreen else WarningAmber
                            )
                        }
                    }
                    if (isLoggedIn && rollState.isVerified) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = "Terverifikasi",
                            tint = SuccessGreen,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(color = SlateBorder)

                if (isLoggedIn) {
                    // Store name & code + copy
                    Surface(
                        color = SlateBackground,
                        border = BorderStroke(1.dp, SlateBorder),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rollState.storeName?.takeIf { it.isNotBlank() } ?: "Toko Terhubung",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SlateTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Kode Toko: ${rollState.storeCode.orEmpty().ifBlank { "-" }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateTextSecondary
                                )
                            }
                            if (!rollState.storeCode.isNullOrBlank()) {
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(rollState.storeCode))
                                        onNotify("Kode toko ${rollState.storeCode} disalin.")
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("roll_copy_store_code_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "Salin Kode Toko",
                                        tint = PrimaryBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (isUnlimited) {
                        Surface(
                            color = SuccessGreenContainer,
                            border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AllInclusive,
                                    contentDescription = null,
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.roll_unlimited_active),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = OnSuccessGreenContainer
                                    )
                                    val untilLabel = rollState.unlimitedUntilWib
                                        ?.takeIf { it.isNotBlank() }
                                        ?: rollState.unlimitedUntil.orEmpty()
                                    if (untilLabel.isNotBlank()) {
                                        Text(
                                            text = "Berlaku s/d $untilLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OnSuccessGreenContainer
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Dual Wallet summary
                    Surface(
                        color = SlateBackground,
                        border = BorderStroke(1.dp, SlateBorder),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Rol Utama", style = MaterialTheme.typography.bodySmall, color = SlateTextSecondary)
                                Text(
                                    text = "${rollState.rollBalance}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SlateTextPrimary
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Rol Cadangan", style = MaterialTheme.typography.bodySmall, color = SlateTextSecondary)
                                Text(
                                    text = "${rollState.reserveRollBalance}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SlateTextPrimary
                                )
                            }
                            if (!rollState.reserveResetWib.isNullOrBlank()) {
                                Text(
                                    text = "Reset cadangan: ${rollState.reserveResetWib}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateTextMuted
                                )
                            }
                            HorizontalDivider(color = SlateBorder)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Sisa Tersedia",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = SlateTextPrimary
                                )
                                Text(
                                    text = if (isUnlimited) "UNLIMITED" else "$remaining Rol",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (isUnlimited) SuccessGreen else if (remaining > 0) PrimaryBlue else DangerRed
                                )
                            }
                        }
                    }

                    if (isMaintenance) {
                        Surface(
                            color = WarningAmberContainer,
                            border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("roll_maintenance_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = WarningAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.roll_maintenance_banner, outboxCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OnWarningAmberContainer
                                )
                            }
                        }
                    } else if (outboxCount > 0) {
                        Surface(
                            color = WarningAmberContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CloudOff,
                                    contentDescription = null,
                                    tint = WarningAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "$outboxCount transaksi di antrean offline",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = OnWarningAmberContainer
                                )
                            }
                        }
                    }

                    if (!rollState.isVerified) {
                        OutlinedButton(
                            onClick = {
                                menuExpanded = false
                                onOpenAuthModal(true)
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("roll_verify_otp_menu_button")
                        ) {
                            Text("Verifikasi OTP (+35 Rol Utama)", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            onSyncClick()
                        },
                        enabled = !isSyncing,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("roll_sync_saldo_button")
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                                color = PrimaryBlue
                            )
                        } else {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.roll_action_sync_balance), fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = {
                            menuExpanded = false
                            openExternalRollStorefrontUrl(
                                context = context,
                                url = rollState.getTopUpUrl(),
                                onError = onNotify
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("roll_topup_storefront_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.roll_action_topup),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    TextButton(
                        onClick = {
                            menuExpanded = false
                            onLogoutRoll()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("roll_logout_store_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            tint = DangerRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.roll_action_logout), color = DangerRed, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    if (!rollState.authRequiredReason.isNullOrBlank()) {
                        Surface(
                            color = DangerRedContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = DangerRed,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = rollState.authRequiredReason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DangerRed
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "Hubungkan akun toko Roll Server untuk memakai Rol Utama, Rol Cadangan harian, dan mode transaksi offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateTextSecondary
                        )
                    }

                    Button(
                        onClick = {
                            menuExpanded = false
                            onOpenAuthModal(false)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("roll_open_auth_modal_button")
                    ) {
                        Text("Masuk / Daftar Akun Toko", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun RollMaintenanceHeaderBadge(
    rollState: RollServerState,
    modifier: Modifier = Modifier
) {
    if (!rollState.isLoggedIn() || !rollState.maintenanceMode) return
    val isUnlimited = rollState.isUnlimitedValid()
    val remaining = rollState.getEffectiveRemainingRolls()
    val balanceLabel = if (isUnlimited) "UNLIMITED" else "$remaining Rol"

    Surface(
        color = WarningAmberContainer,
        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.5f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("roll_maintenance_header_badge")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = WarningAmber,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.roll_maintenance_banner, rollState.outbox.size),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = OnWarningAmberContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Sisa: $balanceLabel",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = OnWarningAmberContainer,
                maxLines = 1
            )
        }
    }
}
