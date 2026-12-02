package com.example.motionlab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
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
import com.example.motionlab.model.AiAssistantCommandResult
import com.example.motionlab.ui.theme.*

@Composable
fun AiAssistantSheet(
  history: List<Pair<String, AiAssistantCommandResult>>,
  isBusy: Boolean,
  canUndo: Boolean,
  onSendPrompt: (String) -> Unit,
  onUndo: () -> Unit,
  onDismiss: () -> Unit
) {
  var prompt by remember { mutableStateOf("") }
  val quickSuggestions = listOf(
    "Apply Cinematic Teal filter & crossfade transitions",
    "Add bold title 'MOTIONLAB STUDIO' and duck BGM to 25%",
    "Switch to 9:16 vertical reel and tighten pacing",
    "Add RGB Glitch effect and 1.25x speed"
  )

  Surface(
    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
    color = MotionLabSurface,
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 320.dp, max = 480.dp)
      .border(1.dp, MotionLabAccent.copy(alpha = 0.4f), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(20.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Column {
            Text("Gemini AI Editing Assistant", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("Real Firebase AI Logic (gemini-3.8-flash)", color = MotionLabTextMuted, fontSize = 10.sp)
          }
        }
        Row {
          if (canUndo) {
            IconButton(onClick = onUndo) {
              Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo AI Edit", tint = MotionLabAccent)
            }
          }
          IconButton(onClick = onDismiss) {
            Icon(Icons.Filled.Close, contentDescription = "Close", tint = MotionLabTextSecondary)
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState())
      ) {
        quickSuggestions.forEach { s ->
          SuggestionChip(
            onClick = { if (!isBusy) onSendPrompt(s) },
            label = { Text(s, fontSize = 11.sp, maxLines = 1) }
          )
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      LazyColumn(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        if (history.isEmpty()) {
          item {
            Text(
              text = "Tell Gemini what to edit on your timeline: filters, effects, transitions, titles, speed, aspect ratio, BGM ducking, or subtitles.",
              color = MotionLabTextSecondary,
              fontSize = 12.sp,
              modifier = Modifier.padding(vertical = 12.dp)
            )
          }
        }
        items(history) { (userMsg, res) ->
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .background(MotionLabElevated)
              .padding(10.dp)
          ) {
            Text("You: $userMsg", color = MotionLabTextSecondary, fontSize = 11.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = res.actionSummary,
              color = if (res.isSuccess) MotionLabAccent else MotionLabError,
              fontWeight = FontWeight.Bold,
              fontSize = 12.sp
            )
            Text(res.appliedChangesDescription, color = MotionLabTextMain, fontSize = 11.sp)
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = prompt,
          onValueChange = { prompt = it },
          placeholder = { Text("Ask Gemini to edit this video...", fontSize = 13.sp) },
          enabled = !isBusy,
          singleLine = true,
          modifier = Modifier
            .weight(1f)
            .testTag("ai_assistant_input")
        )
        IconButton(
          onClick = {
            if (prompt.isNotBlank() && !isBusy) {
              onSendPrompt(prompt)
              prompt = ""
            }
          },
          enabled = !isBusy && prompt.isNotBlank(),
          modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MotionLabPrimary)
            .testTag("ai_assistant_send")
        ) {
          if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
          } else {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White)
          }
        }
      }
    }
  }
}
