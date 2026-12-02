package com.example.motionlab.engine

import com.example.R
import com.example.motionlab.model.*

/**
 * Built-in starter templates for quick project creation.
 * Templates are saved to the user's Firestore workspace when selected and can be
 * fully edited with imported device videos, photos, audio, TTS voiceovers, and Gemini AI.
 */
object SampleData {

  val starterTemplates: List<MotionLabProject> by lazy {
    listOf(sampleMountainProject, sampleBengaliMotivationalProject, sampleCyberpunkReel)
  }

  val sampleMountainProject: MotionLabProject by lazy {
    MotionLabProject(
      id = "tpl_mountain_summit",
      title = "Mountain Summit Documentary",
      description = "Cinematic 16:9 documentary template with three alpine scenes, titles, and synchronized subtitles.",
      aspectRatio = AspectRatio.RATIO_16_9,
      resolution = ExportResolution.RES_1080P,
      fps = 30,
      durationMs = 15000L,
      coverDrawableRes = R.drawable.sample_scenic_mountain,
      coverResName = "sample_scenic_mountain",
      videoClips = listOf(
        VideoClip(
          id = "clip_1",
          name = "Alpine Trailhead",
          thumbnailRes = R.drawable.sample_scenic_mountain,
          durationMs = 5000L,
          startOffsetMs = 0L,
          filter = VideoFilter.CINEMATIC,
          transition = TransitionType.DISSOLVE,
          animation = ClipAnimationStyle.KEN_BURNS_IN
        ),
        VideoClip(
          id = "clip_2",
          name = "Sunset Ridge Walk",
          thumbnailRes = R.drawable.sample_sunset,
          durationMs = 5000L,
          startOffsetMs = 5000L,
          filter = VideoFilter.WARM_GOLD,
          transition = TransitionType.CROSSFADE,
          animation = ClipAnimationStyle.PAN_RIGHT
        ),
        VideoClip(
          id = "clip_3",
          name = "Summit Horizon",
          thumbnailRes = R.drawable.sample_scenic_mountain,
          durationMs = 5000L,
          startOffsetMs = 10000L,
          filter = VideoFilter.CINEMATIC,
          transition = TransitionType.CROSSFADE,
          animation = ClipAnimationStyle.KEN_BURNS_OUT
        )
      ),
      audioTracks = emptyList(),
      subtitles = listOf(
        SubtitleItem("sub_1", 1, 400L, 4800L, "Every summit begins with a single resolute step."),
        SubtitleItem("sub_2", 2, 5200L, 9800L, "Beyond the clouds lies the reward of persistent devotion."),
        SubtitleItem("sub_3", 3, 10200L, 14600L, "Dream bigger than your fears, and conquer your horizon.")
      ),
      textOverlays = listOf(
        TextOverlayItem(
          id = "txt_1",
          text = "Dream Bigger",
          startMs = 0L,
          endMs = 8000L,
          colorHex = "#F5F8F6",
          fontSizeSp = 24,
          animation = TextAnimationStyle.POP_BOUNCE,
          alignmentY = 0.72f
        )
      ),
      scenes = listOf(
        StoryboardScene(
          sceneNumber = 1,
          title = "The Trailhead Awakening",
          visualDescription = "Lone mountaineer gazing toward mist-shrouded peaks under rising sunlight.",
          voiceoverScript = "Every summit begins with a single resolute step.",
          durationSec = 5,
          sceneVisualRes = R.drawable.sample_scenic_mountain,
          cameraMovement = "Slow Cinematic Push In",
          mood = "Contemplative"
        ),
        StoryboardScene(
          sceneNumber = 2,
          title = "The Golden Ridge",
          visualDescription = "Panoramic sweep of rocky ridge illuminated in warm golden light.",
          voiceoverScript = "Beyond the clouds lies the reward of persistent devotion.",
          durationSec = 5,
          sceneVisualRes = R.drawable.sample_sunset,
          cameraMovement = "Wide Pan Right",
          mood = "Epic"
        ),
        StoryboardScene(
          sceneNumber = 3,
          title = "Summit Victory",
          visualDescription = "Overlooking infinite blue horizon and clouds below.",
          voiceoverScript = "Dream bigger than your fears, and conquer your horizon.",
          durationSec = 5,
          sceneVisualRes = R.drawable.sample_scenic_mountain,
          cameraMovement = "Pull Out",
          mood = "Triumphant"
        )
      )
    )
  }

  val sampleBengaliMotivationalProject: MotionLabProject by lazy {
    MotionLabProject(
      id = "tpl_bengali_motivational",
      title = "Bengali Motivational Short",
      description = "9:16 vertical short template with Bengali subtitles and kinetic typography.",
      aspectRatio = AspectRatio.RATIO_9_16,
      resolution = ExportResolution.RES_1080P,
      fps = 30,
      durationMs = 12000L,
      coverDrawableRes = R.drawable.sample_sunset,
      coverResName = "sample_sunset",
      videoClips = listOf(
        VideoClip(
          id = "bg_clip_1",
          name = "Horizon Silhouette",
          thumbnailRes = R.drawable.sample_sunset,
          durationMs = 6000L,
          startOffsetMs = 0L,
          filter = VideoFilter.WARM_GOLD,
          transition = TransitionType.LIGHT_LEAK,
          animation = ClipAnimationStyle.KEN_BURNS_IN
        ),
        VideoClip(
          id = "bg_clip_2",
          name = "Peak Ascent",
          thumbnailRes = R.drawable.sample_scenic_mountain,
          durationMs = 6000L,
          startOffsetMs = 6000L,
          filter = VideoFilter.CINEMATIC,
          transition = TransitionType.CROSSFADE,
          animation = ClipAnimationStyle.PAN_LEFT
        )
      ),
      audioTracks = emptyList(),
      subtitles = listOf(
        SubtitleItem("b_sub_1", 1, 400L, 5800L, "স্বপ্ন দেখতে ভয় পেয়ো না, কারণ সাহসই বিজয়ের প্রথম চাবিকাঠি।"),
        SubtitleItem("b_sub_2", 2, 6200L, 11600L, "আজই শুরু করো, পৃথিবী তোমার অপেক্ষায়।")
      ),
      textOverlays = listOf(
        TextOverlayItem(
          id = "b_txt_1",
          text = "সাহস রাখো",
          startMs = 0L,
          endMs = 6000L,
          colorHex = "#42D9A0",
          fontSizeSp = 26,
          animation = TextAnimationStyle.TYPEWRITER,
          alignmentY = 0.68f
        )
      )
    )
  }

  val sampleCyberpunkReel: MotionLabProject by lazy {
    MotionLabProject(
      id = "tpl_cyberpunk_reel",
      title = "Cyberpunk Neo Reel",
      description = "High-energy neon tech reel with glitch effect and vivid grading.",
      aspectRatio = AspectRatio.RATIO_16_9,
      resolution = ExportResolution.RES_1080P,
      fps = 30,
      durationMs = 10000L,
      activeEffect = VideoEffect.GLITCH_RGB,
      coverDrawableRes = R.drawable.sample_cyberpunk,
      coverResName = "sample_cyberpunk",
      videoClips = listOf(
        VideoClip(
          id = "cb_clip_1",
          name = "Neon Alley Walk",
          thumbnailRes = R.drawable.sample_cyberpunk,
          durationMs = 5000L,
          startOffsetMs = 0L,
          filter = VideoFilter.CYBERPUNK,
          transition = TransitionType.WHIP_PAN,
          animation = ClipAnimationStyle.KEN_BURNS_IN
        ),
        VideoClip(
          id = "cb_clip_2",
          name = "Holographic Nexus",
          thumbnailRes = R.drawable.sample_cyberpunk,
          durationMs = 5000L,
          startOffsetMs = 5000L,
          filter = VideoFilter.CYBERPUNK,
          transition = TransitionType.ZOOM_IN,
          animation = ClipAnimationStyle.KEN_BURNS_OUT
        )
      ),
      audioTracks = emptyList(),
      subtitles = listOf(
        SubtitleItem("cb_sub_1", 1, 300L, 4800L, "Entering the next era of mobile AI video direction."),
        SubtitleItem("cb_sub_2", 2, 5200L, 9600L, "Create. Edit. Direct. Automatically.")
      ),
      textOverlays = listOf(
        TextOverlayItem(
          id = "cb_txt_1",
          text = "MOTIONLAB AI // READY",
          startMs = 0L,
          endMs = 10000L,
          colorHex = "#42D9A0",
          fontSizeSp = 20,
          animation = TextAnimationStyle.NEON_PULSE,
          alignmentY = 0.80f
        )
      )
    )
  }
}
