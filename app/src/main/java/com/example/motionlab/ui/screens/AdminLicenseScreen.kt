package com.example.motionlab.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.firebase.GoogleOAuthScope
import com.example.motionlab.model.*
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.DeveloperViewModel
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

private enum class DurationUnit(val label: String) {
  DAYS("Days (দিন)"),
  WEEKS("Weeks (সপ্তাহ)"),
  MONTHS("Months (মাস)"),
  YEARS("Years (বছর)")
}

private data class DurationPreset(
  val label: String,
  val amount: Int,
  val unit: DurationUnit
)

private val LICENSE_DURATION_PRESETS = listOf(
  DurationPreset("1 Day", 1, DurationUnit.DAYS),
  DurationPreset("7 Days (1W)", 1, DurationUnit.WEEKS),
  DurationPreset("15 Days", 15, DurationUnit.DAYS),
  DurationPreset("30 Days (1M)", 1, DurationUnit.MONTHS),
  DurationPreset("60 Days", 60, DurationUnit.DAYS),
  DurationPreset("100 Days", 100, DurationUnit.DAYS),
  DurationPreset("6 Months", 6, DurationUnit.MONTHS),
  DurationPreset("1 Year", 1, DurationUnit.YEARS),
  DurationPreset("2 Years", 2, DurationUnit.YEARS),
  DurationPreset("5 Years", 5, DurationUnit.YEARS)
)

private fun computeExpiryDateString(amount: Int, unit: DurationUnit): String {
  val safeAmount = amount.coerceIn(1, 3650)
  val cal = Calendar.getInstance()
  when (unit) {
    DurationUnit.DAYS -> cal.add(Calendar.DAY_OF_YEAR, safeAmount)
    DurationUnit.WEEKS -> cal.add(Calendar.DAY_OF_YEAR, safeAmount * 7)
    DurationUnit.MONTHS -> cal.add(Calendar.MONTH, safeAmount)
    DurationUnit.YEARS -> cal.add(Calendar.YEAR, safeAmount)
  }
  val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
  return fmt.format(cal.time)
}

private fun generateRandomLicenseCode(tier: LicenseTier): String {
  val prefix = when (tier) {
    LicenseTier.STUDIO_ENTERPRISE -> "MLAB-ENT"
    LicenseTier.PRO_CREATOR -> "MLAB-PRO"
    LicenseTier.FREE -> "MLAB-STD"
  }
  val token = UUID.randomUUID().toString().uppercase(Locale.US).replace("-", "")
  return "$prefix-${token.substring(0, 4)}-${token.substring(4, 8)}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminLicenseScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel,
  onDisconnectGoogle: () -> Unit
) {
  val context = LocalContext.current
  val googleSession by viewModel.googleAuthManager.session.collectAsState()
  val licenseState by viewModel.licenseState.collectAsState()
  val managedLicenses by viewModel.managedLicenses.collectAsState()
  val auditLogs by viewModel.auditLogs.collectAsState()
  val appUpdateState by viewModel.appUpdateState.collectAsState()
  val providers = remember { viewModel.licenseService.getHonestProviderStatuses() }

  // Strictly true ONLY when logged in with an Admin Google account
  val isAdminLoggedIn = remember(googleSession.isConnected, googleSession.email, licenseState.isAdmin) {
    googleSession.isConnected && (
      licenseState.isAdmin ||
        googleSession.email.trim().lowercase() in LicenseState.BOOTSTRAP_ADMIN_EMAILS
      )
  }

  var licenseKeyInput by remember { mutableStateOf("") }
  var newKeyTier by remember { mutableStateOf(LicenseTier.PRO_CREATOR) }
  var newKeyCode by remember { mutableStateOf(generateRandomLicenseCode(LicenseTier.PRO_CREATOR)) }
  var newKeyQuota by remember { mutableStateOf("500") }

  var durationAmountText by remember { mutableStateOf("30") }
  var durationUnit by remember { mutableStateOf(DurationUnit.DAYS) }
  var useCustomDateString by remember { mutableStateOf(false) }
  var customExpiryDateInput by remember {
    mutableStateOf(computeExpiryDateString(30, DurationUnit.DAYS))
  }

  // Admin In-App Update Publisher state
  var adminReleaseVersionCode by remember(appUpdateState.installedVersionCode) {
    mutableStateOf((appUpdateState.installedVersionCode + 1).toString())
  }
  var adminReleaseVersionName by remember { mutableStateOf("2.0.0") }
  var adminReleaseChannel by remember { mutableStateOf("STABLE") }
  var adminReleaseUrl by remember { mutableStateOf("https://github.com/foysalahamad102/motionlab-ai/releases/latest") }
  var adminReleaseNotes by remember {
    mutableStateOf("• FreeModel HTTP 503 Auto-Retry & Multi-Model Failover\n• In-App Auto Update System\n• Claude-style Code/JSON to 1080p MP4 Video Engine")
  }
  var adminReleaseMandatory by remember { mutableStateOf(false) }

  val calculatedExpiryDate = remember(durationAmountText, durationUnit, useCustomDateString, customExpiryDateInput) {
    if (useCustomDateString && customExpiryDateInput.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) {
      customExpiryDateInput
    } else {
      val amt = durationAmountText.toIntOrNull()?.coerceIn(1, 3650) ?: 30
      computeExpiryDateString(amt, durationUnit)
    }
  }

  val timeFmt = remember { SimpleDateFormat("MMM dd HH:mm", Locale.US) }

  BackHandler { viewModel.navigateTo(ScreenDestination.HOME) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              "Settings, Account & Control",
              color = MotionLabTextMain,
              fontWeight = FontWeight.Bold,
              fontSize = 16.sp
            )
            if (isAdminLoggedIn) {
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = MotionLabAccent.copy(alpha = 0.2f)
              ) {
                Text(
                  text = "ADMIN",
                  color = MotionLabAccent,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.ExtraBold,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
              }
            }
          }
        },
        actions = {
          if (googleSession.isConnected) {
            TextButton(
              onClick = onDisconnectGoogle,
              modifier = Modifier.testTag("sign_out_button")
            ) {
              Icon(
                Icons.AutoMirrored.Filled.Logout,
                contentDescription = "Disconnect Google",
                tint = MotionLabError,
                modifier = Modifier.size(18.dp)
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text("Disconnect", color = MotionLabError, fontSize = 12.sp)
            }
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabSurface)
      )
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      // 1. Central Shared Google Account Connection Card
      item {
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(
              1.dp,
              if (googleSession.isConnected) MotionLabAccent.copy(alpha = 0.45f) else MotionLabBorder,
              RoundedCornerShape(18.dp)
            )
            .testTag("settings_google_connection_card")
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = if (googleSession.isConnected) googleSession.displayName else "Google Account",
                  color = MotionLabTextMain,
                  fontWeight = FontWeight.Bold,
                  fontSize = 16.sp
                )
                Text(
                  text = if (googleSession.isConnected) googleSession.email else "Not connected • Local editing & API keys active",
                  color = MotionLabTextSecondary,
                  fontSize = 12.sp
                )
              }
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (googleSession.isConnected) MotionLabPrimary.copy(alpha = 0.25f) else MotionLabElevated
              ) {
                Text(
                  text = when {
                    isAdminLoggedIn -> "ADMIN CONNECTED"
                    googleSession.isConnected -> "CONNECTED"
                    else -> "LOCAL MODE"
                  },
                  color = if (googleSession.isConnected) MotionLabAccent else MotionLabTextSecondary,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
              }
            }

            if (googleSession.isConnected) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                googleSession.grantedScopes.forEach { grantedScope ->
                  Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MotionLabElevated
                  ) {
                    Text(
                      text = grantedScope.label,
                      color = MotionLabAccent,
                      fontSize = 10.sp,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                  }
                }
              }

              HorizontalDivider(color = MotionLabBorder)

              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Plan & Role", color = MotionLabTextSecondary, fontSize = 12.sp)
                Text(
                  text = if (isAdminLoggedIn) "SUPER ADMIN • UNLIMITED ACCESS" else licenseState.tier.displayName,
                  color = if (isAdminLoggedIn) MotionLabAccent else MotionLabGold,
                  fontWeight = FontWeight.Bold,
                  fontSize = 12.sp
                )
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Monthly Exports", color = MotionLabTextSecondary, fontSize = 12.sp)
                Text(
                  text = if (isAdminLoggedIn) "${licenseState.exportCountMonth} / UNLIMITED"
                  else "${licenseState.exportCountMonth} / ${licenseState.exportMonthlyLimit}",
                  color = MotionLabTextMain,
                  fontWeight = FontWeight.Bold,
                  fontSize = 12.sp
                )
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Active License Key", color = MotionLabTextSecondary, fontSize = 12.sp)
                Text(
                  text = when {
                    isAdminLoggedIn -> "ADMIN-MASTER-KEY (All Features)"
                    licenseState.licenseKey.isNotBlank() -> "${licenseState.licenseKey} (1-Device Locked)"
                    else -> "None (Standard Free User)"
                  },
                  color = MotionLabAccent,
                  fontSize = 12.sp,
                  fontWeight = FontWeight.SemiBold
                )
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Validity & Status", color = MotionLabTextSecondary, fontSize = 12.sp)
                val isExpired = !isAdminLoggedIn &&
                  licenseState.licenseKey.isNotBlank() &&
                  viewModel.licenseService.isExpired(licenseState.expiryDate)
                Text(
                  text = when {
                    isAdminLoggedIn -> "PERMANENT ADMIN ACCESS"
                    licenseState.isSuspended -> "SUSPENDED"
                    isExpired -> "EXPIRED (${licenseState.expiryDate}) • Reverted to Standard User"
                    licenseState.licenseKey.isNotBlank() -> "ACTIVE • Valid until ${licenseState.expiryDate}"
                    else -> "ACTIVE • Standard Free Tier"
                  },
                  color = if (licenseState.isSuspended || isExpired) MotionLabError else MotionLabAccent,
                  fontSize = 12.sp
                )
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                OutlinedButton(
                  onClick = { viewModel.syncActiveProjectToCloudWithAuth() },
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp)
                ) {
                  Text("Sync Projects", color = MotionLabAccent, fontSize = 11.sp)
                }
                OutlinedButton(
                  onClick = { devViewModel.syncDeveloperWorkspaceToCloud() },
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp)
                ) {
                  Text("Sync Dev Hub", color = MotionLabAccent, fontSize = 11.sp)
                }
              }

              if (GoogleOAuthScope.GOOGLE_DRIVE_BACKUP !in googleSession.grantedScopes) {
                OutlinedButton(
                  onClick = {
                    viewModel.requestGoogleDriveBackupScope {
                      viewModel.showSnackbar("Google Drive Backup scope added to your shared session.")
                    }
                  },
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_add_drive_scope_button"),
                  shape = RoundedCornerShape(10.dp)
                ) {
                  Text("Grant Additional Permission: Google Drive Backup", color = MotionLabTextMain, fontSize = 11.sp)
                }
              }

              OutlinedButton(
                onClick = onDisconnectGoogle,
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("disconnect_google_account_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MotionLabError)
              ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Disconnect Google Account", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
              }
            } else {
              Text(
                text = "Sign in with Google to enable Cloud Project Sync, License Activation, or Admin Control Panel.",
                color = MotionLabTextMuted,
                fontSize = 11.sp,
                lineHeight = 15.sp
              )
              Button(
                onClick = {
                  viewModel.googleAuthManager.requestAuthIfNeeded(
                    featureName = "Shared Google Account",
                    reason = "Connect Google once to enable cloud sync, snapshots, and license verification across all MOTIONLAB AI features.",
                    requiredScope = GoogleOAuthScope.CLOUD_SYNC
                  ) {
                    viewModel.showSnackbar("Google account connected for all MOTIONLAB AI cloud features.")
                  }
                },
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("connect_google_account_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary, contentColor = Color.White)
              ) {
                Icon(Icons.Filled.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Connect Google Account", fontWeight = FontWeight.Bold, fontSize = 13.sp)
              }
            }
          }
        }
      }

      // 1b. Settings -> Developer Mode Entry Card
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MotionLabElevated,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabAccent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .clickable { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }
            .testTag("settings_developer_mode_card")
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Box(
              modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MotionLabPrimary.copy(alpha = 0.22f))
                .border(1.dp, MotionLabAccent.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Filled.Code,
                contentDescription = "Developer Mode",
                tint = MotionLabAccent,
                modifier = Modifier.size(22.dp)
              )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Developer Mode",
                color = MotionLabTextMain,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
              )
              Text(
                text = "Claude Code-to-Video Studio, Third-Party Agents, Voice API & Permanent Key Vault",
                color = MotionLabTextSecondary,
                fontSize = 11.sp
              )
            }
            Icon(
              imageVector = Icons.Filled.ChevronRight,
              contentDescription = "Open Developer Mode",
              tint = MotionLabAccent
            )
          }
        }
      }

      // 2. Redeem Verified Firestore License Key (For users activating an admin-issued 1-device key)
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text("Activate 1-Device License Key", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
              Text(
                text = "Device ID: ${viewModel.getInstallationDeviceId().takeLast(8)}",
                color = MotionLabTextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
              )
            }
            Text(
              text = "Each license key is bound to 1 device and automatically expires to a standard user after its validity period.",
              color = MotionLabTextSecondary,
              fontSize = 11.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
              OutlinedTextField(
                value = licenseKeyInput,
                onValueChange = { licenseKeyInput = it },
                placeholder = { Text("Enter admin-issued key (e.g. MLAB-PRO-...)", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier
                  .weight(1f)
                  .testTag("license_key_input")
              )
              Button(
                onClick = {
                  viewModel.redeemLicenseKey(licenseKeyInput)
                  licenseKeyInput = ""
                },
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
                modifier = Modifier.testTag("activate_license_button")
              ) { Text("Activate") }
            }
          }
        }
      }

      // 3. ADMIN PANEL — Strictly rendered ONLY when logged in with an Admin Gmail account
      if (isAdminLoggedIn) {
        item {
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = MotionLabElevated,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.5.dp, MotionLabAccent, RoundedCornerShape(18.dp))
              .testTag("admin_only_license_panel")
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Admin License Key Generator & Manager",
                    color = MotionLabAccent,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp
                  )
                  Text(
                    text = "Logged in as Admin (${googleSession.email}) • 1 Key = 1 Device • Auto-Expiry Enabled",
                    color = MotionLabTextSecondary,
                    fontSize = 11.sp
                  )
                }
                Icon(
                  imageVector = Icons.Filled.VerifiedUser,
                  contentDescription = "Admin Verified",
                  tint = MotionLabAccent,
                  modifier = Modifier.size(24.dp)
                )
              }

              HorizontalDivider(color = MotionLabBorder)

              // License Code + Auto Generate button
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                OutlinedTextField(
                  value = newKeyCode,
                  onValueChange = { newKeyCode = it.uppercase(Locale.US) },
                  label = { Text("License Key Code (Custom or Auto)") },
                  singleLine = true,
                  modifier = Modifier
                    .weight(1f)
                    .testTag("admin_new_license_code_input")
                )
                FilledTonalButton(
                  onClick = { newKeyCode = generateRandomLicenseCode(newKeyTier) },
                  shape = RoundedCornerShape(10.dp)
                ) {
                  Icon(Icons.Filled.Refresh, contentDescription = "Generate Key", modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("New Key", fontSize = 11.sp)
                }
              }

              // Tier selector
              Text("Select License Plan Tier", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(LicenseTier.PRO_CREATOR, LicenseTier.STUDIO_ENTERPRISE).forEach { t ->
                  FilterChip(
                    selected = newKeyTier == t,
                    onClick = {
                      newKeyTier = t
                      if (newKeyCode.startsWith("MLAB-")) {
                        newKeyCode = generateRandomLicenseCode(t)
                      }
                    },
                    label = { Text(t.displayName, fontSize = 11.sp) }
                  )
                }
              }

              // Validity Duration Presets (1 Day to 100 Days, Weeks, Months, Years)
              Text(
                text = "Validity Duration (মেয়াদ নির্ধারণ করুন: ১ দিন - ১০০ দিন / সপ্তাহ / মাস / বছর)",
                color = MotionLabTextMain,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp
              )
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                LICENSE_DURATION_PRESETS.forEach { preset ->
                  val isSelected = !useCustomDateString &&
                    durationAmountText == preset.amount.toString() &&
                    durationUnit == preset.unit
                  FilterChip(
                    selected = isSelected,
                    onClick = {
                      useCustomDateString = false
                      durationAmountText = preset.amount.toString()
                      durationUnit = preset.unit
                      customExpiryDateInput = computeExpiryDateString(preset.amount, preset.unit)
                    },
                    label = { Text(preset.label, fontSize = 11.sp) }
                  )
                }
              }

              // Custom Duration Amount (1 - 100+ Days / Weeks / Months / Years)
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                OutlinedTextField(
                  value = durationAmountText,
                  onValueChange = { raw ->
                    useCustomDateString = false
                    durationAmountText = raw.filter { it.isDigit() }.take(4)
                  },
                  label = { Text("Custom Duration (1-100+)") },
                  singleLine = true,
                  modifier = Modifier.weight(1f)
                )
                Column(modifier = Modifier.weight(1.3f)) {
                  Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                  ) {
                    DurationUnit.entries.forEach { unit ->
                      FilterChip(
                        selected = !useCustomDateString && durationUnit == unit,
                        onClick = {
                          useCustomDateString = false
                          durationUnit = unit
                        },
                        label = { Text(unit.label.substringBefore(" "), fontSize = 10.sp) }
                      )
                    }
                  }
                }
              }

              // Monthly Export Quota + Calculated Expiry Summary
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                OutlinedTextField(
                  value = newKeyQuota,
                  onValueChange = { newKeyQuota = it.filter { ch -> ch.isDigit() }.take(6) },
                  label = { Text("Monthly Export Quota") },
                  singleLine = true,
                  modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                  value = if (useCustomDateString) customExpiryDateInput else calculatedExpiryDate,
                  onValueChange = {
                    useCustomDateString = true
                    customExpiryDateInput = it.take(10)
                  },
                  label = { Text("Expiry Date (YYYY-MM-DD)") },
                  singleLine = true,
                  modifier = Modifier.weight(1.2f)
                )
              }

              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MotionLabSurface,
                modifier = Modifier.fillMaxWidth()
              ) {
                Row(
                  modifier = Modifier.padding(10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  Icon(
                    imageVector = Icons.Filled.PhonelinkLock,
                    contentDescription = null,
                    tint = MotionLabAccent,
                    modifier = Modifier.size(18.dp)
                  )
                  Text(
                    text = "Strict 1-Device Lock (maxDevices = 1) • Expires on $calculatedExpiryDate and automatically reverts to a standard user.",
                    color = MotionLabTextSecondary,
                    fontSize = 11.sp
                  )
                }
              }

              Button(
                onClick = {
                  val codeToIssue = newKeyCode.trim().ifBlank { generateRandomLicenseCode(newKeyTier) }
                  viewModel.adminCreateLicense(
                    code = codeToIssue,
                    tier = newKeyTier,
                    maxDevices = 1,
                    exportMonthlyLimit = newKeyQuota.toIntOrNull() ?: 500,
                    expiryDate = calculatedExpiryDate
                  )
                  newKeyCode = generateRandomLicenseCode(newKeyTier)
                },
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("admin_issue_license_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary, contentColor = Color.White)
              ) {
                Icon(Icons.Filled.VpnKey, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = "Create 1-Device License Key (Valid until $calculatedExpiryDate)",
                  fontWeight = FontWeight.Bold,
                  fontSize = 12.sp
                )
              }

              // Issued Licenses List
              if (managedLicenses.isNotEmpty()) {
                HorizontalDivider(color = MotionLabBorder)
                Text(
                  text = "Issued License Keys (${managedLicenses.size})",
                  color = MotionLabTextMain,
                  fontWeight = FontWeight.Bold,
                  fontSize = 13.sp
                )
                managedLicenses.forEach { lic ->
                  val isLicExpired = viewModel.licenseService.isExpired(lic.expiryDate)
                  Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MotionLabSurface,
                    modifier = Modifier
                      .fillMaxWidth()
                      .border(
                        1.dp,
                        when {
                          !lic.active || isLicExpired -> MotionLabError.copy(alpha = 0.4f)
                          lic.assignedUserId.isNotBlank() -> MotionLabAccent.copy(alpha = 0.4f)
                          else -> MotionLabBorder
                        },
                        RoundedCornerShape(12.dp)
                      )
                  ) {
                    Column(
                      modifier = Modifier.padding(12.dp),
                      verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                      ) {
                        Row(
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                          Text(
                            text = lic.code,
                            color = MotionLabTextMain,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace
                          )
                          IconButton(
                            onClick = {
                              val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                              clipboard?.setPrimaryClip(ClipData.newPlainText("License Key", lic.code))
                              viewModel.showSnackbar("Copied license key: ${lic.code}")
                            },
                            modifier = Modifier.size(28.dp)
                          ) {
                            Icon(
                              Icons.Filled.ContentCopy,
                              contentDescription = "Copy License Key",
                              tint = MotionLabAccent,
                              modifier = Modifier.size(15.dp)
                            )
                          }
                        }

                        Surface(
                          shape = RoundedCornerShape(6.dp),
                          color = when {
                            !lic.active -> MotionLabError.copy(alpha = 0.2f)
                            isLicExpired -> MotionLabWarning.copy(alpha = 0.2f)
                            else -> MotionLabPrimary.copy(alpha = 0.25f)
                          }
                        ) {
                          Text(
                            text = when {
                              !lic.active -> "REVOKED"
                              isLicExpired -> "EXPIRED"
                              else -> "ACTIVE"
                            },
                            color = when {
                              !lic.active -> MotionLabError
                              isLicExpired -> MotionLabWarning
                              else -> MotionLabAccent
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                          )
                        }
                      }

                      Text(
                        text = "${lic.resolvedTier().displayName} • Expires: ${lic.expiryDate} • Max 1 Device",
                        color = MotionLabTextSecondary,
                        fontSize = 11.sp
                      )
                      Text(
                        text = if (lic.assignedEmail.isNotBlank()) {
                          "Bound User: ${lic.assignedEmail} • Device: ${lic.assignedDeviceId.ifBlank { "1/1 Bound" }}"
                        } else {
                          "Unclaimed (0/1 Device Bound)"
                        },
                        color = if (lic.assignedEmail.isNotBlank()) MotionLabAccent else MotionLabTextMuted,
                        fontSize = 11.sp
                      )

                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                      ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                          Text(
                            text = if (lic.active) "Key Enabled" else "Key Disabled",
                            color = MotionLabTextSecondary,
                            fontSize = 11.sp
                          )
                          Switch(
                            checked = lic.active,
                            onCheckedChange = { viewModel.adminToggleLicense(lic.code, it) }
                          )
                        }
                        IconButton(
                          onClick = { viewModel.adminDeleteLicense(lic.code) }
                        ) {
                          Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "Delete License Key",
                            tint = MotionLabError,
                            modifier = Modifier.size(18.dp)
                          )
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        }

        // 3b. ADMIN-ONLY: Live In-App Auto Update Publisher (Firestore /appReleases/latest)
        item {
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = MotionLabElevated,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.5.dp, MotionLabAccent.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
              .testTag("admin_in_app_update_publisher_card")
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Admin In-App Auto Update Publisher",
                    color = MotionLabAccent,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp
                  )
                  Text(
                    text = "Push a live update to all users in real time via Firestore (/appReleases/latest)",
                    color = MotionLabTextSecondary,
                    fontSize = 11.sp
                  )
                }
                Icon(
                  imageVector = Icons.Filled.SystemUpdate,
                  contentDescription = "Publish Update",
                  tint = MotionLabAccent,
                  modifier = Modifier.size(22.dp)
                )
              }

              HorizontalDivider(color = MotionLabBorder)

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                OutlinedTextField(
                  value = adminReleaseVersionCode,
                  onValueChange = { adminReleaseVersionCode = it.filter { ch -> ch.isDigit() }.take(6) },
                  label = { Text("Version Code (Int)") },
                  singleLine = true,
                  modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                  value = adminReleaseVersionName,
                  onValueChange = { adminReleaseVersionName = it.take(24) },
                  label = { Text("Version Name") },
                  singleLine = true,
                  modifier = Modifier.weight(1f)
                )
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  listOf("STABLE", "BETA").forEach { ch ->
                    FilterChip(
                      selected = adminReleaseChannel == ch,
                      onClick = { adminReleaseChannel = ch },
                      label = { Text(ch, fontSize = 11.sp) }
                    )
                  }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  Text("Mandatory Update", color = MotionLabTextSecondary, fontSize = 11.sp)
                  Switch(
                    checked = adminReleaseMandatory,
                    onCheckedChange = { adminReleaseMandatory = it }
                  )
                }
              }

              OutlinedTextField(
                value = adminReleaseUrl,
                onValueChange = { adminReleaseUrl = it },
                label = { Text("HTTPS APK / Release Download URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
              )

              OutlinedTextField(
                value = adminReleaseNotes,
                onValueChange = { adminReleaseNotes = it },
                label = { Text("Release Notes (Changelog)") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
              )

              Button(
                onClick = {
                  val vCode = adminReleaseVersionCode.toIntOrNull() ?: (appUpdateState.installedVersionCode + 1)
                  viewModel.adminPublishAppUpdate(
                    versionCode = vCode,
                    versionName = adminReleaseVersionName,
                    channel = adminReleaseChannel,
                    downloadUrl = adminReleaseUrl,
                    releaseNotes = adminReleaseNotes,
                    mandatory = adminReleaseMandatory
                  )
                },
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("admin_publish_update_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary, contentColor = Color.White)
              ) {
                Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = "Publish Live Auto-Update (v$adminReleaseVersionName • Build $adminReleaseVersionCode)",
                  fontWeight = FontWeight.Bold,
                  fontSize = 12.sp
                )
              }
            }
          }
        }
      }

      // 3c. In-App Auto Update System Card (For All Users)
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(
              1.dp,
              if (appUpdateState.isUpdateAvailable) MotionLabAccent else MotionLabBorder,
              RoundedCornerShape(16.dp)
            )
            .testTag("in_app_auto_update_settings_card")
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                Icon(
                  imageVector = Icons.Filled.SystemUpdate,
                  contentDescription = "In-App Auto Update",
                  tint = MotionLabAccent,
                  modifier = Modifier.size(22.dp)
                )
                Column {
                  Text(
                    text = "In-App Auto Update System",
                    color = MotionLabTextMain,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                  )
                  Text(
                    text = "Installed: v${appUpdateState.installedVersionName} (Build ${appUpdateState.installedVersionCode}) • Channel: ${appUpdateState.selectedChannel}",
                    color = MotionLabTextSecondary,
                    fontSize = 11.sp
                  )
                }
              }

              Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (appUpdateState.isUpdateAvailable) MotionLabAccent.copy(alpha = 0.2f)
                else MotionLabPrimary.copy(alpha = 0.2f)
              ) {
                Text(
                  text = if (appUpdateState.isUpdateAvailable) "UPDATE READY" else "UP TO DATE",
                  color = MotionLabAccent,
                  fontWeight = FontWeight.Bold,
                  fontSize = 10.sp,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
              }
            }

            Text(
              text = appUpdateState.statusMessage,
              color = if (appUpdateState.isUpdateAvailable) MotionLabAccent else MotionLabTextMuted,
              fontSize = 11.sp
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Auto-Check for Updates on Launch", color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("Automatically checks Firestore release channel in real time", color = MotionLabTextMuted, fontSize = 10.sp)
              }
              Switch(
                checked = appUpdateState.autoCheckEnabled,
                onCheckedChange = { viewModel.setAutoUpdateCheckEnabled(it) }
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Auto-Download Update Packages", color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("Pre-downloads new releases in the background when available", color = MotionLabTextMuted, fontSize = 10.sp)
              }
              Switch(
                checked = appUpdateState.autoDownloadEnabled,
                onCheckedChange = { viewModel.setAutoUpdateDownloadEnabled(it) }
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              OutlinedButton(
                onClick = { viewModel.checkForAppUpdatesNow() },
                modifier = Modifier
                  .weight(1f)
                  .testTag("check_for_updates_now_button"),
                shape = RoundedCornerShape(10.dp)
              ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Check for Updates", fontSize = 11.sp, color = MotionLabAccent)
              }

              if (appUpdateState.isUpdateAvailable) {
                Button(
                  onClick = { viewModel.openInAppUpdateDialog() },
                  modifier = Modifier
                    .weight(1f)
                    .testTag("open_update_dialog_button"),
                  shape = RoundedCornerShape(10.dp),
                  colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary, contentColor = Color.White)
                ) {
                  Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text = "Update to v${appUpdateState.latestRelease?.versionName ?: ""}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                  )
                }
              }
            }
          }
        }
      }

      // 4. Feature Permissions Status (Admin override toggles shown ONLY when isAdminLoggedIn)
      item {
        Text(
          text = if (isAdminLoggedIn) "Feature Permissions (Admin Full Access & Override)" else "Active Feature Permissions",
          color = MotionLabTextMain,
          fontWeight = FontWeight.Bold,
          fontSize = 14.sp
        )
      }

      items(FeaturePermission.entries) { perm ->
        val enabled = isAdminLoggedIn || viewModel.licenseService.hasPermission(licenseState, perm)
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(perm.title, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
              Text(perm.description, color = MotionLabTextMuted, fontSize = 11.sp)
            }
            if (isAdminLoggedIn) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MotionLabPrimary.copy(alpha = 0.25f)
              ) {
                Text(
                  text = "ADMIN UNLOCKED",
                  color = MotionLabAccent,
                  fontWeight = FontWeight.Bold,
                  fontSize = 10.sp,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
              }
            } else {
              Text(
                text = if (enabled) "ENABLED" else "PRO LICENSE REQUIRED",
                color = if (enabled) MotionLabAccent else MotionLabTextMuted,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
              )
            }
          }
        }
      }

      // 5. Honest Provider & Engine Capability Registry
      item {
        Text("AI & Rendering Engine Status (Honest Runtime Report)", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
      }

      items(providers, key = { it.id }) { p ->
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Icon(
              imageVector = if (p.isConfigured) Icons.Filled.CheckCircle else Icons.Filled.Cancel,
              contentDescription = null,
              tint = if (p.isConfigured) MotionLabAccent else MotionLabTextMuted,
              modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(p.name, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(
                  text = if (p.isConfigured) "ACTIVE" else "NOT CONFIGURED",
                  color = if (p.isConfigured) MotionLabAccent else MotionLabWarning,
                  fontWeight = FontWeight.Bold,
                  fontSize = 10.sp
                )
              }
              Text("${p.category} • ${p.modelName}", color = MotionLabTextSecondary, fontSize = 11.sp)
              Text(p.quotaInfo, color = MotionLabTextMuted, fontSize = 10.sp)
            }
          }
        }
      }

      // 6. Immutable Firestore Audit Log Feed (Shown to Admin)
      if (isAdminLoggedIn) {
        item {
          Text("Admin Cloud Audit Logs (${auditLogs.size})", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }

        if (auditLogs.isEmpty()) {
          item {
            Text("No audit events logged yet.", color = MotionLabTextMuted, fontSize = 12.sp)
          }
        } else {
          items(auditLogs.take(20), key = { it.id }) { log ->
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MotionLabSurface,
              modifier = Modifier.fillMaxWidth()
            ) {
              Column(modifier = Modifier.padding(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text(log.eventType, color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                  Text(timeFmt.format(Date(log.timestamp)), color = MotionLabTextMuted, fontSize = 10.sp)
                }
                Text(log.description, color = MotionLabTextMain, fontSize = 12.sp)
              }
            }
          }
        }
      }
    }
  }
}
