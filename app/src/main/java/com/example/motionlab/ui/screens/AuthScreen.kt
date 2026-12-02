package com.example.motionlab.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.motionlab.firebase.GoogleAuthRequest
import com.example.motionlab.firebase.GoogleAuthSessionState
import com.example.motionlab.ui.theme.*

/**
 * Shared, on-demand Google Authentication interface for MOTIONLAB AI.
 *
 * Shown ONLY when the user accesses a Google-dependent feature (or clicks Connect in Settings):
 * - Mode 1 (Full One-Time Sign-In): Signs in once with Google and reuses the session across all features.
 * - Mode 2 (Incremental Scope Request): Already signed in — requests ONLY the newly needed permission
 *   without repeating full Google Sign-In.
 * - Cancelling ALWAYS returns cleanly to the previous screen with all local & API-key features usable.
 */
@Composable
fun SharedGoogleAuthModal(
  session: GoogleAuthSessionState,
  request: GoogleAuthRequest,
  onSignInClicked: (android.content.Context, CredentialManager, kotlinx.coroutines.CoroutineScope) -> Unit,
  onApproveIncrementalScope: () -> Unit,
  onCancel: () -> Unit
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }

  BackHandler(enabled = true) {
    if (!session.isSigningIn) onCancel()
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black.copy(alpha = 0.72f))
      .clickable(enabled = !session.isSigningIn) { onCancel() }
      .padding(20.dp),
    contentAlignment = Alignment.Center
  ) {
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = MotionLabSurface,
      modifier = Modifier
        .fillMaxWidth()
        .widthIn(max = 420.dp)
        .border(1.dp, MotionLabAccent.copy(alpha = 0.38f), RoundedCornerShape(22.dp))
        .clickable(enabled = false) {}
        .testTag("shared_google_auth_modal")
    ) {
      Column(
        modifier = Modifier.padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
              modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MotionLabElevated)
                .padding(5.dp),
              contentAlignment = Alignment.Center
            ) {
              Image(
                painter = painterResource(id = R.drawable.ic_motionlab_logo),
                contentDescription = "MOTIONLAB AI",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
              )
            }
            Text(
              text = if (request.isIncrementalScopeOnly) "Additional Google Permission" else "Connect Google Account",
              color = MotionLabTextMain,
              fontWeight = FontWeight.Bold,
              fontSize = 15.sp
            )
          }
          IconButton(
            onClick = { if (!session.isSigningIn) onCancel() },
            modifier = Modifier
              .size(36.dp)
              .testTag("shared_google_auth_close")
          ) {
            Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = MotionLabTextSecondary)
          }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Feature context badge
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MotionLabElevated,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Icon(
                imageVector = if (request.isIncrementalScopeOnly) Icons.Filled.VerifiedUser else Icons.Filled.CloudDone,
                contentDescription = null,
                tint = MotionLabAccent,
                modifier = Modifier.size(16.dp)
              )
              Text(
                text = request.featureName,
                color = MotionLabAccent,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
              )
            }
            Text(
              text = request.reason,
              color = MotionLabTextSecondary,
              fontSize = 12.sp,
              lineHeight = 16.sp
            )
            if (request.isIncrementalScopeOnly && session.email.isNotBlank()) {
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                text = "Signed in as ${session.email} • Scope: ${request.requiredScope.label}",
                color = MotionLabTextMain,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
              )
            } else {
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                text = "Sign in once to unlock all Google-connected features across MOTIONLAB AI. Local editing and API-key providers remain independent.",
                color = MotionLabTextMuted,
                fontSize = 11.sp,
                lineHeight = 15.sp
              )
            }
          }
        }

        if (!session.authError.isNullOrBlank()) {
          Spacer(modifier = Modifier.height(12.dp))
          val errText = session.authError
          val sha1Match = remember(errText) {
            Regex("""APK SHA-1:\s*([0-9A-Fa-f:]{40,60})""").find(errText)?.groupValues?.getOrNull(1)
          }
          val expectedFirebaseSha1 = "66:2E:EA:1C:FF:8D:9E:53:ED:7A:9A:4C:15:6E:D8:AD:B3:25:7B:5B"
          val isMismatchedApk = !sha1Match.isNullOrBlank() && !sha1Match.equals(expectedFirebaseSha1, ignoreCase = true)
          var copiedSha by remember(errText) { mutableStateOf(false) }
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MotionLabError.copy(alpha = 0.14f),
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, MotionLabError.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Text(
                text = errText,
                color = MotionLabError,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                textAlign = TextAlign.Center
              )
              if (isMismatchedApk) {
                Text(
                  text = "এই APK-টি পুরনো কী ($sha1Match) দিয়ে সাইন করা। AI Studio থেকে Push to GitHub করে নতুন APK ডাউনলোড করুন এবং আগের অ্যাপ আনইনস্টল করে নতুনটি ইনস্টল করুন (Expected SHA-1: $expectedFirebaseSha1)।",
                  color = MotionLabGold,
                  fontSize = 11.sp,
                  lineHeight = 15.sp,
                  textAlign = TextAlign.Center,
                  fontWeight = FontWeight.SemiBold
                )
              }
              if (!sha1Match.isNullOrBlank()) {
                OutlinedButton(
                  onClick = {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("MOTIONLAB APK SHA-1", sha1Match))
                    copiedSha = true
                  },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  modifier = Modifier.height(34.dp)
                ) {
                  Text(
                    text = if (copiedSha) "SHA-1 Copied!" else "Copy APK SHA-1",
                    color = MotionLabTextMain,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                  )
                }
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(18.dp))

        if (request.isIncrementalScopeOnly) {
          Button(
            onClick = onApproveIncrementalScope,
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("shared_google_approve_scope_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary, contentColor = Color.White)
          ) {
            Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Allow ${request.requiredScope.label}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
          }
        } else {
          Button(
            onClick = { onSignInClicked(context, credentialManager, scope) },
            enabled = !session.isSigningIn,
            modifier = Modifier
              .fillMaxWidth()
              .height(50.dp)
              .testTag("google_sign_in_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary, contentColor = Color.White)
          ) {
            if (session.isSigningIn) {
              CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = Color.White,
                strokeWidth = 2.dp
              )
              Spacer(modifier = Modifier.width(10.dp))
              Text("Connecting Google...", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            } else {
              Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(10.dp))
              Text("Continue with Google", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
          }
        }

        Spacer(modifier = Modifier.height(8.dp))

        TextButton(
          onClick = onCancel,
          enabled = !session.isSigningIn,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("shared_google_auth_cancel")
        ) {
          Text("Not Now (Stay Offline / Local)", color = MotionLabTextSecondary, fontSize = 12.sp)
        }
      }
    }
  }
}
