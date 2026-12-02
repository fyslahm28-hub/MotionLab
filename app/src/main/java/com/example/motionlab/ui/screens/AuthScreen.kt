package com.example.motionlab.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.motionlab.firebase.attemptAutoSignIn
import com.example.motionlab.firebase.onGoogleSignInClicked
import com.example.motionlab.ui.theme.*

@Composable
fun AuthScreen(
  onAuthSuccess: () -> Unit
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }

  var isCheckingAuto by remember { mutableStateOf(true) }
  var isSigningIn by remember { mutableStateOf(false) }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(Unit) {
    attemptAutoSignIn(
      context = context,
      credentialManager = credentialManager,
      onAuthSuccess = {
        isCheckingAuto = false
        onAuthSuccess()
      },
      onUnauthenticated = {
        isCheckingAuto = false
      },
      scope = scope
    )
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(
        Brush.verticalGradient(
          listOf(MotionLabBackground, Color(0xFF0E211B), MotionLabBackground)
        )
      )
      .systemBarsPadding()
      .padding(24.dp),
    contentAlignment = Alignment.Center
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .widthIn(max = 440.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Box(
        modifier = Modifier
          .size(92.dp)
          .clip(RoundedCornerShape(24.dp))
          .background(MotionLabElevated)
          .border(1.5.dp, MotionLabAccent.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
          .padding(14.dp),
        contentAlignment = Alignment.Center
      ) {
        Image(
          painter = painterResource(id = R.drawable.ic_motionlab_logo),
          contentDescription = "MOTIONLAB AI Logo",
          modifier = Modifier.fillMaxSize(),
          contentScale = ContentScale.Fit
        )
      }

      Spacer(modifier = Modifier.height(18.dp))

      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          text = "MOTION",
          color = MotionLabTextMain,
          fontSize = 26.sp,
          fontWeight = FontWeight.ExtraBold,
          letterSpacing = 1.sp
        )
        Text(
          text = "LAB AI",
          color = MotionLabAccent,
          fontSize = 26.sp,
          fontWeight = FontWeight.ExtraBold,
          letterSpacing = 1.sp
        )
      }

      Spacer(modifier = Modifier.height(6.dp))

      Text(
        text = "Create. Edit. Direct. Automatically.",
        color = MotionLabTextSecondary,
        fontSize = 14.sp,
        textAlign = TextAlign.Center
      )

      Spacer(modifier = Modifier.height(24.dp))

      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MotionLabSurface,
        modifier = Modifier
          .fillMaxWidth()
          .border(1.dp, MotionLabBorder, RoundedCornerShape(20.dp))
      ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          AuthFeatureItem(
            icon = Icons.Filled.AutoAwesome,
            title = "Real Gemini AI Production & Assistant",
            desc = "Autonomous scripts, scene plans, voiceovers, and timeline edits powered by Firebase AI Logic."
          )
          AuthFeatureItem(
            icon = Icons.Filled.MovieCreation,
            title = "On-Device Video Editor & MP4 Renderer",
            desc = "Multi-track timeline, filters, transitions, text overlays, and hardware H.264 MP4 rendering."
          )
          AuthFeatureItem(
            icon = Icons.Filled.Subtitles,
            title = "Voiceover & SRT Studio",
            desc = "Real speech synthesis (Bengali & English), audio transcription, and .SRT import/export."
          )
          AuthFeatureItem(
            icon = Icons.Filled.CloudDone,
            title = "Cloud Project Sync & Version History",
            desc = "Automatic Firestore backup, snapshots, and verified license permissions per Google account."
          )
        }
      }

      Spacer(modifier = Modifier.height(24.dp))

      if (errorMessage != null) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MotionLabError.copy(alpha = 0.14f),
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabError.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
        ) {
          Text(
            text = errorMessage ?: "",
            color = MotionLabError,
            fontSize = 12.sp,
            modifier = Modifier.padding(12.dp),
            textAlign = TextAlign.Center
          )
        }
        Spacer(modifier = Modifier.height(14.dp))
      }

      Button(
        onClick = {
          errorMessage = null
          isSigningIn = true
          onGoogleSignInClicked(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
              isSigningIn = false
              onAuthSuccess()
            },
            onAuthError = { msg ->
              isSigningIn = false
              errorMessage = msg
            },
            scope = scope,
            onAuthCancelled = {
              isSigningIn = false
            }
          )
        },
        enabled = !isSigningIn && !isCheckingAuto,
        modifier = Modifier
          .fillMaxWidth()
          .height(54.dp)
          .testTag("google_sign_in_button"),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
          containerColor = MotionLabPrimary,
          contentColor = Color.White
        )
      ) {
        if (isSigningIn || isCheckingAuto) {
          CircularProgressIndicator(
            modifier = Modifier.size(22.dp),
            color = Color.White,
            strokeWidth = 2.5.dp
          )
          Spacer(modifier = Modifier.width(10.dp))
          Text(
            text = if (isCheckingAuto) "Checking session..." else "Signing in...",
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
          )
        } else {
          Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(10.dp))
          Text(
            text = "Continue with Google",
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
          )
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      Text(
        text = "Your projects, assets metadata, and version snapshots are securely scoped to your Google account.",
        color = MotionLabTextMuted,
        fontSize = 11.sp,
        textAlign = TextAlign.Center,
        lineHeight = 16.sp
      )
    }
  }
}

@Composable
private fun AuthFeatureItem(
  icon: ImageVector,
  title: String,
  desc: String
) {
  Row(verticalAlignment = Alignment.Top) {
    Box(
      modifier = Modifier
        .size(34.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(MotionLabElevated),
      contentAlignment = Alignment.Center
    ) {
      Icon(icon, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(18.dp))
    }
    Spacer(modifier = Modifier.width(12.dp))
    Column {
      Text(title, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
      Text(desc, color = MotionLabTextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
    }
  }
}
