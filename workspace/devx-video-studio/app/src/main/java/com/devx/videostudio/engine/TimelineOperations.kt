package com.devx.videostudio.engine

import com.devx.videostudio.model.VideoClip

object TimelineOperations {
    fun splitClipAt(clip: VideoClip, offsetMs: Long): Pair<VideoClip, VideoClip>? {
        val splitPoint = clip.startMs + (offsetMs * clip.speed).toLong()
        if (splitPoint <= clip.startMs + 100 || splitPoint >= clip.endMs - 100) return null
        val first = clip.copy(id = "${clip.id}_a", endMs = splitPoint)
        val second = clip.copy(id = "${clip.id}_b", startMs = splitPoint)
        return first to second
    }

    fun trimClip(clip: VideoClip, newStartMs: Long, newEndMs: Long): VideoClip {
        val clampedStart = newStartMs.coerceAtLeast(0L)
        val clampedEnd = newEndMs.coerceAtLeast(clampedStart + 200L)
        return clip.copy(startMs = clampedStart, endMs = clampedEnd)
    }
}
