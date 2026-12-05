package com.jarvis.assistant.network

// Count pending outbound bytes, not time: this is an initial queue budget,
// not a claim about the network's bandwidth or a measured latency target.
private const val LIVE_VIDEO_BACKLOG_BYTES = 64L * 1024L

/** Preview frames may be discarded; voice and explicitly requested snapshots are not throttled here. */
internal fun skipLiveVideoFrame(periodic: Boolean, queuedBytes: () -> Long): Boolean =
    periodic && queuedBytes() >= LIVE_VIDEO_BACKLOG_BYTES
