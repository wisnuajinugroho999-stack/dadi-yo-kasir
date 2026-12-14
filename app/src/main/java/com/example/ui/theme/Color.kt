package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

// Immutable brand contrast color (always pure white on top of colored accents/gradients)
val OnBrandWhite = Color(0xFFFFFFFF)

var PrimaryBlue by mutableStateOf(Color(0xFF1D4ED8))
    private set
var PrimaryBlueDark by mutableStateOf(Color(0xFF1E40AF))
    private set
var PrimaryBlueContainer by mutableStateOf(Color(0xFFDBEAFE))
    private set
var OnPrimaryBlueContainer by mutableStateOf(Color(0xFF1E3A8A))
    private set

var PureWhite by mutableStateOf(Color(0xFFFFFFFF))
    private set
var SlateBackground by mutableStateOf(Color(0xFFF8FAFC))
    private set
var SlateSurfaceVariant by mutableStateOf(Color(0xFFF1F5F9))
    private set
var SlateBorder by mutableStateOf(Color(0xFFE2E8F0))
    private set
var SlateTextPrimary by mutableStateOf(Color(0xFF0F172A))
    private set
var SlateTextSecondary by mutableStateOf(Color(0xFF475569))
    private set
var SlateTextMuted by mutableStateOf(Color(0xFF64748B))
    private set

var DangerRed by mutableStateOf(Color(0xFFDC2626))
    private set
var DangerRedContainer by mutableStateOf(Color(0xFFFEE2E2))
    private set
var OnDangerRedContainer by mutableStateOf(Color(0xFF991B1B))
    private set

var SuccessGreen by mutableStateOf(Color(0xFF16A34A))
    private set
var SuccessGreenContainer by mutableStateOf(Color(0xFFDCFCE7))
    private set
var OnSuccessGreenContainer by mutableStateOf(Color(0xFF14532D))
    private set

var WarningAmber by mutableStateOf(Color(0xFFD97706))
    private set
var WarningAmberContainer by mutableStateOf(Color(0xFFFEF3C7))
    private set
var OnWarningAmberContainer by mutableStateOf(Color(0xFF78350F))
    private set

var InfoTeal by mutableStateOf(Color(0xFF0F766E))
    private set
var InfoTealContainer by mutableStateOf(Color(0xFFCCFBF1))
    private set
var OnInfoTealContainer by mutableStateOf(Color(0xFF134E4A))
    private set

internal fun applyKasirColorPalette(darkTheme: Boolean) {
    if (darkTheme) {
        PrimaryBlue = Color(0xFF3B82F6)
        PrimaryBlueDark = Color(0xFF2563EB)
        PrimaryBlueContainer = Color(0xFF1E3A5F)
        OnPrimaryBlueContainer = Color(0xFFDBEAFE)

        PureWhite = Color(0xFF1E293B)
        SlateBackground = Color(0xFF0F172A)
        SlateSurfaceVariant = Color(0xFF273549)
        SlateBorder = Color(0xFF334155)
        SlateTextPrimary = Color(0xFFF8FAFC)
        SlateTextSecondary = Color(0xFFCBD5E1)
        SlateTextMuted = Color(0xFF94A3B8)

        DangerRed = Color(0xFFEF4444)
        DangerRedContainer = Color(0xFF450A0A)
        OnDangerRedContainer = Color(0xFFFECACA)

        SuccessGreen = Color(0xFF22C55E)
        SuccessGreenContainer = Color(0xFF052E16)
        OnSuccessGreenContainer = Color(0xFFBBF7D0)

        WarningAmber = Color(0xFFF59E0B)
        WarningAmberContainer = Color(0xFF451A03)
        OnWarningAmberContainer = Color(0xFFFDE68A)

        InfoTeal = Color(0xFF14B8A6)
        InfoTealContainer = Color(0xFF042F2E)
        OnInfoTealContainer = Color(0xFF99F6E4)
    } else {
        PrimaryBlue = Color(0xFF1D4ED8)
        PrimaryBlueDark = Color(0xFF1E40AF)
        PrimaryBlueContainer = Color(0xFFDBEAFE)
        OnPrimaryBlueContainer = Color(0xFF1E3A8A)

        PureWhite = Color(0xFFFFFFFF)
        SlateBackground = Color(0xFFF8FAFC)
        SlateSurfaceVariant = Color(0xFFF1F5F9)
        SlateBorder = Color(0xFFE2E8F0)
        SlateTextPrimary = Color(0xFF0F172A)
        SlateTextSecondary = Color(0xFF475569)
        SlateTextMuted = Color(0xFF64748B)

        DangerRed = Color(0xFFDC2626)
        DangerRedContainer = Color(0xFFFEE2E2)
        OnDangerRedContainer = Color(0xFF991B1B)

        SuccessGreen = Color(0xFF16A34A)
        SuccessGreenContainer = Color(0xFFDCFCE7)
        OnSuccessGreenContainer = Color(0xFF14532D)

        WarningAmber = Color(0xFFD97706)
        WarningAmberContainer = Color(0xFFFEF3C7)
        OnWarningAmberContainer = Color(0xFF78350F)

        InfoTeal = Color(0xFF0F766E)
        InfoTealContainer = Color(0xFFCCFBF1)
        OnInfoTealContainer = Color(0xFF134E4A)
    }
}
