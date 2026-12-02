package com.example.motionlab.ui.screens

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
import androidx.compose.ui.platform.testTag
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
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminLicenseScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel,
  onDisconnectGoogle: () -> Unit
) {
  val googleSession by viewModel.googleAuthManager.session.collectAsState()
  val licenseState by viewModel.licenseState.collectAsState()
  val managedLicenses by viewModel.managedLicenses.collectAsState()
  val auditLogs by viewModel.auditLogs.collectAsState()
  val providers = remember { viewModel.licenseService.getHonestProviderStatuses() }

  var licenseKeyInput by remember { mutableStateOf("") }
  var newKeyCode by remember { mutableStateOf("") }
  var newKeyTier by remember { mutableStateOf(LicenseTier.PRO_CREATOR) }
  var newKeyQuota by remember { mutableStateOf("100") }

  val timeFmt = remember { SimpleDateFormat("MMM dd HH:mm", Locale.US) }

  BackHandler { viewModel.navigateTo(ScreenDestination.HOME) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = { Text("Settings, Account & Control", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        actions = {
          if (googleSession.isConnected) {
            TextButton(
              onClick = onDisconnectGoogle,
              modifier = Modifier.testTag("sign_out_button")
            ) {
              Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Disconnect Google", tint = MotionLabError, modifier = Modifier.size(18.dp))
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
                  text = if (googleSession.isConnected) "CONNECTED" else "LOCAL MODE",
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
                  text = if (licenseState.isAdmin) "ADMIN • ${licenseState.tier.displayName}" else licenseState.tier.displayName,
                  color = if (licenseState.isAdmin) MotionLabAccent else MotionLabGold,
                  fontWeight = FontWeight.Bold,
                  fontSize = 12.sp
                )
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Monthly Exports", color = MotionLabTextSecondary, fontSize = 12.sp)
                Text("${licenseState.exportCountMonth} / ${licenseState.exportMonthlyLimit}", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Active License Key", color = MotionLabTextSecondary, fontSize = 12.sp)
                Text(licenseState.licenseKey.ifBlank { "None (Free Tier)" }, color = MotionLabAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Status", color = MotionLabTextSecondary, fontSize = 12.sp)
                Text(
                  text = if (licenseState.isSuspended) "SUSPENDED" else "ACTIVE • Expires ${licenseState.expiryDate}",
                  color = if (licenseState.isSuspended) MotionLabError else MotionLabAccent,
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
                text = "Sign in once only when you need Cloud Project Sync, Cloud Version History, or License Verification. Built-in Gemini AI and third-party API keys work independently.",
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
                text = "Claude Studio, Third-Party Agents, Voice API, MCP & Key Vault",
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

      // 2. Redeem Verified Firestore License Key
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Activate License Key", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
              OutlinedTextField(
                value = licenseKeyInput,
                onValueChange = { licenseKeyInput = it },
                placeholder = { Text("Enter admin-issued key...", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("license_key_input")
              )
              Button(
                onClick = {
                  viewModel.redeemLicenseKey(licenseKeyInput)
                  licenseKeyInput = ""
                },
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
                modifier = Modifier.testTag("activate_license_button")
              ) { Text("Verify") }
            }
          }
        }
      }

      // 3. Feature Permissions Status (Editable ONLY by Admins via Firestore)
      item {
        Text(
          text = if (licenseState.isAdmin) "Feature Permissions (Admin Override)" else "Active Feature Permissions",
          color = MotionLabTextMain,
          fontWeight = FontWeight.Bold,
          fontSize = 14.sp
        )
      }

      items(FeaturePermission.entries) { perm ->
        val enabled = viewModel.licenseService.hasPermission(licenseState, perm)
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
            if (licenseState.isAdmin) {
              Switch(
                checked = perm in licenseState.activePermissions,
                onCheckedChange = { viewModel.adminToggleOwnPermission(perm) },
                colors = SwitchDefaults.colors(checkedThumbColor = MotionLabAccent, checkedTrackColor = MotionLabPrimary)
              )
            } else {
              Text(
                text = if (enabled) "ENABLED" else "LOCKED",
                color = if (enabled) MotionLabAccent else MotionLabTextMuted,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
              )
            }
          }
        }
      }

      // 4. Admin-Only License Issuance Console
      if (licenseState.isAdmin) {
        item {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = MotionLabElevated,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, MotionLabAccent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text("Admin License Issuer (Firestore /licenses)", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
              OutlinedTextField(
                value = newKeyCode,
                onValueChange = { newKeyCode = it },
                label = { Text("License Code") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
              )
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LicenseTier.entries.forEach { t ->
                  FilterChip(
                    selected = newKeyTier == t,
                    onClick = { newKeyTier = t },
                    label = { Text(t.displayName.substringBefore(" "), fontSize = 11.sp) }
                  )
                }
              }
              OutlinedTextField(
                value = newKeyQuota,
                onValueChange = { newKeyQuota = it.filter { ch -> ch.isDigit() } },
                label = { Text("Monthly Export Limit") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
              )
              Button(
                onClick = {
                  viewModel.adminCreateLicense(
                    code = newKeyCode,
                    tier = newKeyTier,
                    maxDevices = 3,
                    exportMonthlyLimit = newKeyQuota.toIntOrNull() ?: 100,
                    expiryDate = "2028-12-31"
                  )
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
              ) { Text("Issue Verified License Key") }

              if (managedLicenses.isNotEmpty()) {
                HorizontalDivider(color = MotionLabBorder)
                Text("Issued Licenses (${managedLicenses.size})", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                managedLicenses.forEach { lic ->
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(lic.code, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                      Text(
                        "${lic.resolvedTier().displayName} • ${if (lic.assignedEmail.isNotBlank()) "Claimed by ${lic.assignedEmail}" else "Unassigned"}",
                        color = MotionLabTextMuted,
                        fontSize = 10.sp
                      )
                    }
                    Switch(
                      checked = lic.active,
                      onCheckedChange = { viewModel.adminToggleLicense(lic.code, it) }
                    )
                  }
                }
              }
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

      // 6. Immutable Firestore Audit Log Feed
      item {
        Text("Cloud Audit Logs (${auditLogs.size})", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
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
