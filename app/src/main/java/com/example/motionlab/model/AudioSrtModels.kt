package com.example.motionlab.model

data class VoicePreset(
  val id: String,
  val name: String,
  val language: String,
  val gender: String,
  val description: String,
  val tags: List<String>,
  val speed: Float = 1.0f,
  val pitch: Float = 1.0f
)

data class AudioSourceFile(
  val id: String,
  val fileName: String,
  val format: String, // MP3, WAV, M4A, AAC, OGG
  val durationMs: Long,
  val fileSize: String,
  val uriString: String = ""
)

data class SrtSubtitleTrack(
  val id: String,
  val title: String,
  val language: String,
  val items: List<SubtitleItem>
) {
  fun toSrtString(): String {
    val sb = StringBuilder()
    items.sortedBy { it.startMs }.forEachIndexed { i, sub ->
      sb.append("${i + 1}\n")
      sb.append("${formatTimestamp(sub.startMs)} --> ${formatTimestamp(sub.endMs)}\n")
      sb.append("${sub.text}\n\n")
    }
    return sb.toString()
  }

  companion object {
    fun formatTimestamp(ms: Long): String {
      val hours = ms / 3600000
      val minutes = (ms % 3600000) / 60000
      val seconds = (ms % 60000) / 1000
      val millis = ms % 1000
      return String.format("%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    fun parseSrt(srtContent: String): List<SubtitleItem> {
      val list = mutableListOf<SubtitleItem>()
      val blocks = srtContent.trim().split(Regex("(\r?\n){2,}"))
      for (block in blocks) {
        val lines = block.trim().lines()
        if (lines.size >= 3) {
          val idx = lines[0].trim().toIntOrNull() ?: list.size + 1
          val timeParts = lines[1].split("-->")
          if (timeParts.size == 2) {
            val startMs = parseTimestamp(timeParts[0].trim())
            val endMs = parseTimestamp(timeParts[1].trim())
            val text = lines.drop(2).joinToString(" ")
            list.add(SubtitleItem(
              id = "sub_${System.currentTimeMillis()}_$idx",
              index = idx,
              startMs = startMs,
              endMs = endMs,
              text = text
            ))
          }
        }
      }
      return list
    }

    private fun parseTimestamp(ts: String): Long {
      val clean = ts.replace(',', '.')
      val parts = clean.split(':')
      if (parts.size == 3) {
        val h = parts[0].toLongOrNull() ?: 0L
        val m = parts[1].toLongOrNull() ?: 0L
        val secParts = parts[2].split('.')
        val s = secParts.getOrNull(0)?.toLongOrNull() ?: 0L
        val ms = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
        return (h * 3600 + m * 60 + s) * 1000 + ms
      }
      return 0L
    }
  }
}
