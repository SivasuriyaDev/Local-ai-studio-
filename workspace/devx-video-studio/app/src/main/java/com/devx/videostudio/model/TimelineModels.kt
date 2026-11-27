package com.devx.videostudio.model

data class VideoClip(
    val id: String,
    val sourceUri: String,
    val startMs: Long,
    val endMs: Long,
    val speed: Float = 1.0f,
    val muted: Boolean = false,
) {
    val durationMs: Long get() = ((endMs - startMs) / speed).toLong().coerceAtLeast(100L)
}

data class TimelineState(
    val clips: List<VideoClip> = emptyList(),
    val playheadMs: Long = 0L,
    val selectedClipId: String? = null,
    val exportProgress: Float = 0f,
    val isExporting: Boolean = false,
) {
    val totalDurationMs: Long get() = clips.sumOf { it.durationMs }
}
