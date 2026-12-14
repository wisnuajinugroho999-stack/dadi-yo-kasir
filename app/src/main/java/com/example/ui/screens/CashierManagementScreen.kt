package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.UserAccount
import com.example.ui.components.UserAvatar
import com.example.ui.theme.DangerRed
import com.example.ui.theme.DangerRedContainer
import com.example.ui.theme.OnDangerRedContainer
import com.example.ui.theme.OnSuccessGreenContainer
import com.example.ui.theme.PrimaryBlue
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SlateBackground
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateTextMuted
import com.example.ui.theme.SlateTextPrimary
import com.example.ui.theme.SlateTextSecondary
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenContainer
import com.example.ui.viewmodel.KasirViewModel

@Composable
fun CashierManagementScreen(viewModel: KasirViewModel) {
    val users by viewModel.users.collectAsStateWithLifecycle()
    val cashiers = remember(users) { users.filter { !it.isAdmin } }

    var showDialog by remember { mutableStateOf(false) }
    var editingCashier by remember { mutableStateOf<UserAccount?>(null) }
    var generatedTokenPopup by remember { mutableStateOf<Triple<String, String, String>?>(null) } // nama, username, token

    val clipboardManager = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBackground)
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    text = "Daftar Akun Karyawan (${cashiers.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = SlateTextPrimary
                )
            }

            if (cashiers.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = PureWhite),
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Belum ada akun karyawan. Klik 'Tambah Karyawan Baru' di bawah untuk membuat akun Karyawan.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateTextSecondary,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            } else {
                items(cashiers, key = { it.id }) { kasir ->
                    val isBlocked = kasir.isBlocked

                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = PureWhite),
                        border = BorderStroke(1.dp, if (isBlocked) DangerRed.copy(alpha = 0.45f) else SlateBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(fotoUrl = kasir.fotoUrl, name = kasir.nama, sizeDp = 48)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(kasir.nama, style = MaterialTheme.typography.titleMedium, color = SlateTextPrimary)
                                    Text(
                                        buildString {
                                            if (kasir.username.isNotBlank()) {
                                                append("Username: ${kasir.username} • ")
                                            }
                                            append("Token: ${kasir.tokenKasir.ifBlank { "KASIR-XXXXXX" }}")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PrimaryBlue,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val token = kasir.tokenKasir.ifBlank { "KASIR-000000" }
                                        clipboardManager.setText(AnnotatedString(token))
                                        viewModel.emitMessage("Token berhasil disalin!")
                                    },
                                    modifier = Modifier.testTag("cashier_copy_token_${kasir.id}")
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Salin Token", tint = PrimaryBlue)
                                }
                                IconButton(
                                    onClick = {
                                        viewModel.resetCashierToken(kasir.id) { newToken ->
                                            clipboardManager.setText(AnnotatedString(newToken))
                                            generatedTokenPopup = Triple(kasir.nama, kasir.username, newToken)
                                        }
                                    },
                                    modifier = Modifier.testTag("cashier_reset_token_${kasir.id}")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Reset Token", tint = PrimaryBlue)
                                }
                                IconButton(
                                    onClick = {
                                        editingCashier = kasir
                                        showDialog = true
                                    },
                                    modifier = Modifier.testTag("cashier_edit_${kasir.id}")
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit Karyawan", tint = PrimaryBlue)
                                }
                                IconButton(
                                    onClick = { viewModel.deleteCashier(kasir) },
                                    modifier = Modifier.testTag("cashier_delete_${kasir.id}")
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Hapus Karyawan", tint = DangerRed)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = if (isBlocked) DangerRedContainer else SuccessGreenContainer,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = if (isBlocked) {
                                            "Status: DIBLOKIR (Akses kasir dinonaktifkan)"
                                        } else {
                                            "Status: AKTIF • Login via Username, Sandi & Token"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isBlocked) OnDangerRedContainer else OnSuccessGreenContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        viewModel.adminSetCashierOrDeviceBlocked(
                                            userId = kasir.id,
                                            cashierEmail = kasir.email,
                                            devicePhone = kasir.activeDevicePhone,
                                            blocked = !isBlocked
                                        )
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = if (isBlocked) SuccessGreen else DangerRed
                                    ),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("cashier_block_toggle_${kasir.id}"),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isBlocked) Icons.Default.CheckCircle else Icons.Default.Block,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isBlocked) "Aktifkan" else "Blokir", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(
            color = PureWhite,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, SlateBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = {
                    editingCashier = null
                    showDialog = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .navigationBarsPadding()
                    .height(52.dp)
                    .testTag("cashier_add_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Tambah Karyawan Baru", fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showDialog) {
        CashierFormDialog(
            initial = editingCashier,
            viewModel = viewModel,
            onDismiss = { showDialog = false },
            onSave = { nama, username, password, confirmPassword ->
                viewModel.saveCashier(
                    existingId = editingCashier?.id,
                    nama = nama,
                    username = username,
                    password = password,
                    confirmPassword = confirmPassword,
                    noTelepon = "",
                    fotoUrl = editingCashier?.fotoUrl.orEmpty(),
                    email = ""
                ) { token ->
                    showDialog = false
                    generatedTokenPopup = Triple(nama.trim(), username.trim(), token)
                    clipboardManager.setText(AnnotatedString(token))
                }
            }
        )
    }

    generatedTokenPopup?.let { (empName, empUsername, empToken) ->
        AlertDialog(
            onDismissRequest = { generatedTokenPopup = null },
            title = { Text("Akses Login Karyawan Siap") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Berikan Username, Kata Sandi, dan Token berikut kepada ${empName.ifBlank { "karyawan" }} untuk login:")
                    Surface(
                        color = SlateBackground,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (empUsername.isNotBlank()) {
                                Text(
                                    text = "Username: $empUsername",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SlateTextPrimary
                                )
                            }
                            Text(
                                text = empToken,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = PrimaryBlue,
                                modifier = Modifier.testTag("cashier_generated_token_text")
                            )
                        }
                    }
                    Text("Token telah disalin otomatis ke clipboard.", style = MaterialTheme.typography.bodySmall, color = SlateTextMuted)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(empToken))
                        generatedTokenPopup = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue)
                ) {
                    Text("Salin Token & Tutup")
                }
            }
        )
    }
}

@Composable
private fun CashierFormDialog(
    initial: UserAccount?,
    viewModel: KasirViewModel,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit
) {
    val sanitizedInitialPassword = remember(initial) {
        initial?.password?.takeIf { !it.startsWith("$2") }.orEmpty()
    }
    var nama by remember { mutableStateOf(initial?.nama ?: "") }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var password by remember { mutableStateOf(sanitizedInitialPassword) }
    var confirmPassword by remember { mutableStateOf(sanitizedInitialPassword) }
    var showPass by remember { mutableStateOf(false) }
    var showConfirmPass by remember { mutableStateOf(false) }

    val users by viewModel.users.collectAsStateWithLifecycle()
    val trimmedUsername = username.trim()
    val duplicateUser = remember(users, trimmedUsername, initial?.id) {
        if (trimmedUsername.isEmpty()) {
            null
        } else {
            users.firstOrNull {
                it.id != initial?.id && it.username.trim().equals(trimmedUsername, ignoreCase = true)
            }
        }
    }
    val isDuplicateUsername = duplicateUser != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Tambah Akun Karyawan" else "Edit Akun Karyawan") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nama,
                    onValueChange = { nama = it },
                    label = { Text("Nama Lengkap Karyawan *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("cashier_name_input")
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username Login Karyawan *") },
                    singleLine = true,
                    isError = isDuplicateUsername,
                    supportingText = if (isDuplicateUsername) {
                        {
                            Text(
                                text = "Username '$trimmedUsername' sudah dipakai. Silakan buat username lain.",
                                color = DangerRed
                            )
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth().testTag("cashier_username_input")
                )
                if (isDuplicateUsername) {
                    Surface(
                        color = DangerRedContainer,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cashier_duplicate_username_warning")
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
                                text = "Username '$trimmedUsername' sudah dipakai oleh ${duplicateUser.nama}. Silakan buat username lain.",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = DangerRed
                            )
                        }
                    }
                }
                val isNewEmployee = initial == null
                val passwordMismatch = password != confirmPassword
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(if (isNewEmployee) "Kata Sandi *" else "Kata Sandi Baru (Opsional)") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { showPass = !showPass }) {
                            Icon(
                                imageVector = if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showPass) "Sembunyikan kata sandi" else "Tampilkan kata sandi"
                            )
                        }
                    },
                    visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = if (!isNewEmployee && password.isEmpty() && confirmPassword.isEmpty()) {
                        { Text("Kosongkan jika tidak ingin mengganti kata sandi.") }
                    } else null,
                    modifier = Modifier.fillMaxWidth().testTag("cashier_password_input")
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = { Text(if (isNewEmployee) "Konfirmasi Kata Sandi *" else "Konfirmasi Kata Sandi Baru") },
                    singleLine = true,
                    isError = (password.isNotEmpty() || confirmPassword.isNotEmpty()) && passwordMismatch,
                    trailingIcon = {
                        IconButton(onClick = { showConfirmPass = !showConfirmPass }) {
                            Icon(
                                imageVector = if (showConfirmPass) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showConfirmPass) "Sembunyikan konfirmasi kata sandi" else "Tampilkan konfirmasi kata sandi"
                            )
                        }
                    },
                    supportingText = if ((password.isNotEmpty() || confirmPassword.isNotEmpty()) && passwordMismatch) {
                        {
                            Text(
                                text = "Kata sandi dan konfirmasi kata sandi harus sama.",
                                color = DangerRed
                            )
                        }
                    } else null,
                    visualTransformation = if (showConfirmPass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().testTag("cashier_confirm_password_input")
                )
            }
        },
        confirmButton = {
            val isNewEmployee = initial == null
            val passwordMismatch = password != confirmPassword
            val passwordReady = if (isNewEmployee) {
                password.isNotEmpty() && !passwordMismatch
            } else {
                (password.isEmpty() && confirmPassword.isEmpty()) || (password.isNotEmpty() && !passwordMismatch)
            }
            val fieldsComplete = nama.trim().isNotEmpty() &&
                trimmedUsername.isNotEmpty() &&
                !isDuplicateUsername &&
                passwordReady
            Button(
                onClick = {
                    when {
                        isDuplicateUsername -> {
                            viewModel.emitMessage("Username '$trimmedUsername' sudah dipakai oleh ${duplicateUser.nama}. Silakan buat username lain.")
                        }
                        passwordMismatch -> {
                            viewModel.emitMessage("Kata sandi dan konfirmasi kata sandi harus sama.")
                        }
                        else -> {
                            onSave(nama, username, password, confirmPassword)
                        }
                    }
                },
                enabled = fieldsComplete,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDuplicateUsername) DangerRed else PrimaryBlue
                ),
                modifier = Modifier.testTag("cashier_save_button")
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
