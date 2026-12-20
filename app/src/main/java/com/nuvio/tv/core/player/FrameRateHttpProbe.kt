package com.nuvio.tv.core.player

import android.content.Context
import android.media.MediaExtractor
import android.util.Log
import kotlin.math.max
import com.nuvio.tv.core.player.FrameRateUtils.FrameRateDetection

fun FrameRateUtils.detectFrameRateWithOkHttpProbe(
    context: Context,
    sourceUrl: String,
    headers: Map<String, String> = emptyMap(),
    mimeType: String? = null,
    filename: String? = null,
    isCancelled: () -> Boolean = NEVER_CANCELLED
): FrameRateDetection? {
    // This probe writes video snippets to a temporary file. Usenet stays
    // memory-backed; use the player's extractor/decoded-format AFR path.
    if (com.nuvio.tv.core.usenet.UsenetSidecar.isSessionUrl(sourceUrl)) return null
    val scheme = parseUriScheme(sourceUrl)
    if (scheme == "data") {
        // Addon-embedded inline HLS playlists (data:...;base64,<m3u8>) cannot be fetched
        // over HTTP; decode the playlist and probe its absolute media segment URLs.
        return detectFrameRateFromHlsPlaylist(
            context = context,
            playlistUrl = sourceUrl,
            headers = headers,
            playlistFile = null,
            isCancelled = isCancelled
        )
    }
    if (scheme != "http" && scheme != "https") return null
    if (isLiveStreamUrl(sourceUrl)) return null

    val targetUrl = if (isResolveProxyUrl(sourceUrl)) {
        extractEmbeddedResolveUrl(sourceUrl)?.takeIf { parseUriScheme(it) == "http" || parseUriScheme(it) == "https" } ?: sourceUrl
    } else {
        sourceUrl
    }

    val tempFile = try {
        java.io.File.createTempFile("afr_probe_", ".tmp", context.cacheDir)
    } catch (e: Exception) {
        Log.w(TAG, "Failed to create temp file for AFR probe: ${e.message}")
        return null
    }

    try {
        // Pay cold debrid/CDN TTFB on a tiny Range so the real 4 MB head + moov/Tracks tail
        // run on a warmed origin/connection instead of racing the preflight budget.
        warmHttpOriginForAfrProbe(targetUrl, headers, isCancelled)

        // Pass 1: Head Range Probe (first 4 MB - bytes=0-4194303)
        val headMaxBytes = 4_194_304L + 65_536L
        val headResult = fetchHttpRangeToFile(
            targetUrl, headers, "bytes=0-4194303", headMaxBytes, tempFile, fileOffset = 0L,
            isCancelled = isCancelled
        )
        if (isCancelled()) return null
        val isMp4Detected = isMp4Source(targetUrl, mimeType, filename) || hasFtypAtom(tempFile)
        val isMkvDetected = isMkvSource(targetUrl, mimeType, filename) || hasEbmlHeader(tempFile)

        // HLS playlists carry no container metadata the file probes can read; resolve the
        // playlist to a media segment and measure its timestamps instead. On failure fall
        // through to the regular file probes in case the mime hint was wrong.
        if (isHlsSource(targetUrl, mimeType, filename) || fileStartsWithHlsPlaylist(tempFile)) {
            detectFrameRateFromHlsPlaylist(
                context = context,
                playlistUrl = targetUrl,
                headers = headers,
                playlistFile = tempFile,
                isCancelled = isCancelled
            )?.let { return it }
        }

        if (headResult.success && tempFile.length() > 0) {
            // For MP4/MKV files where moov/header is in the first 4MB, probe immediately.
            // If moov is not in the first 4MB (Legacy MP4), skip local probing to save ~4.5s wasted parsing stall.
            //
            // Pass 1 uses a truncated head range only — never run MediaExtractor timestamp
            // sampling here. Sampling ~350 frames on an incomplete MKV/MP4 can hang for the
            // full OkHttp preflight budget and starve NextLib/extractor fallbacks (MPV total
            // AFR await is only ~18s). Declared KEY_FRAME_RATE / NextLib on the head chunk is enough.
            if (isMkvDetected) {
                val mkvDetection = probeMkvFromHeadAndSparseTracks(
                    context = context,
                    targetUrl = targetUrl,
                    headers = headers,
                    tempFile = tempFile,
                    rangeSatisfied = headResult.rangeSatisfied,
                    isCancelled = isCancelled
                )
                if (mkvDetection != null) return mkvDetection
                Log.d(TAG, "MKV OkHttp probe exhausted; aborting for full-URL NextLib/extractor fallback")
                return null
            }

            if (!isMp4Detected || hasMoovAtom(tempFile)) {
                val detection = detectFrameRateFromLocalFile(
                    context = context,
                    file = tempFile,
                    allowTimestampSampling = false
                )
                if (detection != null) {
                    Log.d(TAG, "OkHttp AFR probe Pass 1 (head 4MB) succeeded: FPS=${detection.snapped}")
                    return detection
                }
            } else {
                Log.d(TAG, "Pass 1 head 4MB does not contain 'moov' atom; proceeding directly to Pass 2 tail probe")
            }
        }

        // Pass 2: Sparse File Head (ftyp) + Tail (moov) for Legacy MP4/MOV
        // Writing tail at fileOffset=tailStart via RandomAccessFile preserves exact MP4 atom offsets (stco/co64) without breaking FFmpeg container parser.
        if (isMp4Detected) {
            if (!headResult.rangeSatisfied) {
                Log.w(TAG, "CDN did not satisfy Range (no HTTP 206); skipping MP4 tail probe")
                return null
            }
            if (isCancelled()) return null
            val contentLength = headResult.totalContentLength
                ?: fetchContentLength(targetUrl, headers, isCancelled)
            if (contentLength > 4_194_304L) {
                val nextBoxOffset = resolveMp4TailStartAfterMdat(
                    targetUrl = targetUrl,
                    headers = headers,
                    tempFile = tempFile,
                    contentLength = contentLength,
                    isCancelled = isCancelled
                )
                if (nextBoxOffset == null || nextBoxOffset >= contentLength) {
                    Log.w(TAG, "MP4 box parsing could not resolve mdat end, aborting probe")
                    return null
                }
                val tailStart = nextBoxOffset

                val tailSizeBytes = contentLength - tailStart
                // Apply a safety limit (e.g. max 128 MB) to prevent excessive network usage
                val safeTailSizeBytes = tailSizeBytes.coerceAtMost(134_217_728L)
                val tailRange = "bytes=$tailStart-${tailStart + safeTailSizeBytes - 1}"
                val tailMaxBytes = safeTailSizeBytes + 65_536L

                Log.d(TAG, "OkHttp AFR probe Pass 2 fetching range $tailRange (size: $safeTailSizeBytes bytes)")

                // Strategy A: Sparse offset file (Head at 0, Tail at original tailStart)
                // Preserves exact co64/stco sample chunk offsets for Android Stagefright native MPEG4Extractor.
                // On ext4/f2fs, sparse file takes only 14 MB physical disk space despite 23GB+ reported file length.
                val usableSpace = runCatching { context.cacheDir.usableSpace }.getOrDefault(0L)
                if (usableSpace > 50_000_000L) { // Requires only 50 MB usable disk space for 14 MB sparse blocks
                    val tailResultSparse = fetchHttpRangeToFile(
                        targetUrl, headers, tailRange, tailMaxBytes, tempFile, fileOffset = tailStart,
                        isCancelled = isCancelled
                    )
                    if (tailResultSparse.success && tailResultSparse.rangeSatisfied && tempFile.length() > 0) {
                        val detection = detectFrameRateFromLocalFile(context, tempFile)
                        if (detection != null) {
                            Log.d(TAG, "OkHttp AFR probe Pass 2 (sparse head+tail file) succeeded for MP4: FPS=${detection.snapped}")
                            return detection
                        }
                    }
                }

                // Strategy B: Compact file fallback (Head 4MB + Tail concatenated)
                if (isCancelled()) return null
                tempFile.delete()
                val headResultCompact = fetchHttpRangeToFile(
                    targetUrl, headers, "bytes=0-4194303", headMaxBytes, tempFile, fileOffset = 0L,
                    isCancelled = isCancelled
                )
                if (headResultCompact.success && headResultCompact.rangeSatisfied) {
                    val compactOffset = tempFile.length()
                    val tailResultCompact = fetchHttpRangeToFile(
                        targetUrl, headers, tailRange, tailMaxBytes, tempFile, fileOffset = compactOffset,
                        isCancelled = isCancelled
                    )
                    if (tailResultCompact.success && tailResultCompact.rangeSatisfied && tempFile.length() > 0) {
                        patchMdatHeaderForCompactMp4(tempFile, compactOffset)
                        val detection = detectFrameRateFromLocalFile(context, tempFile)
                        if (detection != null) {
                            Log.d(TAG, "OkHttp AFR probe Pass 2 (compact head+tail file) succeeded for MP4: FPS=${detection.snapped}")
                            return detection
                        }
                    }
                }
            }
        }
    } catch (e: Throwable) {
        Log.w(TAG, "OkHttp AFR probe failed: ${e.message}")
    } finally {
        runCatching { tempFile.delete() }
    }
    return null
}
/**
 * MKV OkHttp path:
 * 1) Truncate torn EBML at the last complete Segment child, probe locally (no sample loop)
 * 2) If Tracks is missing/incomplete and CDN supports Range, SeekHead-sparse-fetch Tracks
 */
internal fun FrameRateUtils.probeMkvFromHeadAndSparseTracks(
    context: Context,
    targetUrl: String,
    headers: Map<String, String>,
    tempFile: java.io.File,
    rangeSatisfied: Boolean,
    isCancelled: () -> Boolean = NEVER_CANCELLED
): FrameRateDetection? {
    val layout = MatroskaAfrProbe.analyzeHead(tempFile)
    if (layout != null) {
        val before = tempFile.length()
        val truncated = MatroskaAfrProbe.truncateToSafePrefix(tempFile, layout)
        if (truncated != null && truncated < before) {
            Log.d(TAG, "MKV safe EBML truncate: $before -> $truncated bytes")
        }
        // Attachment-heavy releases push the first Cluster tens of MB in, far past the head
        // window, and a Cluster-less head makes demuxers discard the Tracks they just parsed.
        if (truncated != null && layout.tracksCompleteInPrefix && !layout.clusterInPrefix) {
            val patched = MatroskaAfrProbe.appendStubClusterForHeadProbe(
                file = tempFile,
                layout = layout,
                contentEnd = truncated
            )
            if (patched != null) {
                Log.d(TAG, "MKV head has no Cluster; appended stub Cluster (length=$patched)")
            } else {
                Log.w(TAG, "MKV head has no Cluster and stub Cluster patch failed")
            }
        }
    }

    detectFrameRateFromLocalFile(
        context = context,
        file = tempFile,
        allowTimestampSampling = allowMkvLocalTimestampSampling(tempFile)
    )?.let { detection ->
        Log.d(TAG, "OkHttp AFR MKV Pass 1 (safe head) succeeded: FPS=${detection.snapped}")
        return detection
    }

    if (!rangeSatisfied) {
        Log.w(TAG, "CDN did not satisfy Range (no HTTP 206); skipping MKV Tracks sparse probe")
        return null
    }

    val tracksOffset = layout?.tracksAbsoluteOffset
    if (tracksOffset == null || tracksOffset < 0L) {
        Log.d(TAG, "MKV SeekHead did not resolve Tracks offset; skipping sparse probe")
        return null
    }

    // Tracks already fully in the safe prefix but NextLib still failed — sparse won't help
    // (likely missing DefaultDuration). Fall through to full-URL fallbacks.
    if (layout.tracksCompleteInPrefix) {
        Log.d(TAG, "MKV Tracks already complete in head but FPS not found; skipping sparse probe")
        return null
    }

    val usableSpace = runCatching { context.cacheDir.usableSpace }.getOrDefault(0L)
    if (usableSpace < 50_000_000L) {
        Log.w(TAG, "Insufficient cache space for MKV sparse Tracks probe")
        return null
    }

    // Peek Tracks header to learn exact element size, then fetch the full element (capped).
    if (isCancelled()) return null
    val peekBytes = 64L
    val peekFile = java.io.File(tempFile.parentFile, "afr_mkv_tracks_peek_${tempFile.name}")
    try {
        val peekResult = fetchHttpRangeToFile(
            url = targetUrl,
            headers = headers,
            rangeHeader = "bytes=$tracksOffset-${tracksOffset + peekBytes - 1}",
            maxBytes = peekBytes,
            targetFile = peekFile,
            fileOffset = 0L,
            isCancelled = isCancelled
        )
        if (!peekResult.success || !peekResult.rangeSatisfied || peekFile.length() < 4L) {
            Log.w(TAG, "MKV Tracks header peek failed")
            return null
        }
        val peekBuf = peekFile.readBytes()
        val tracksHeader = MatroskaAfrProbe.readElementFromBufferStart(peekBuf, tracksOffset)
        if (tracksHeader == null || tracksHeader.id != MatroskaAfrProbe.ID_TRACKS || tracksHeader.unknownSize) {
            Log.w(TAG, "MKV Tracks peek did not yield a sized Tracks element")
            return null
        }
        val tracksTotalSize = tracksHeader.headerSize + tracksHeader.dataSize
        if (tracksTotalSize <= 0L || tracksTotalSize > MatroskaAfrProbe.MAX_TRACKS_FETCH_BYTES) {
            Log.w(TAG, "MKV Tracks element size $tracksTotalSize outside probe limits")
            return null
        }

        // Keep the safe prefix at 0, then append Tracks contiguously at EOF. Writing at the
        // remote absolute offset creates a sparse hole that breaks Matroska demuxers.
        if (layout != null && layout.safePrefixLength > 0L && tempFile.length() > layout.safePrefixLength) {
            MatroskaAfrProbe.truncateToSafePrefix(tempFile, layout)
        }
        val tracksWriteOffset = tempFile.length()

        val tracksRange = "bytes=$tracksOffset-${tracksOffset + tracksTotalSize - 1}"
        Log.d(TAG, "OkHttp AFR MKV Pass 2 fetching Tracks range $tracksRange (append at $tracksWriteOffset)")
        val tracksResult = fetchHttpRangeToFile(
            url = targetUrl,
            headers = headers,
            rangeHeader = tracksRange,
            maxBytes = tracksTotalSize + 4_096L,
            targetFile = tempFile,
            fileOffset = tracksWriteOffset,
            isCancelled = isCancelled
        )
        if (!tracksResult.success || !tracksResult.rangeSatisfied) {
            Log.w(TAG, "MKV Tracks sparse fetch failed")
            return null
        }

        // Same rule as Pass 1: a Cluster-less file makes demuxers discard the Tracks they
        // just parsed, so terminate the sparse file with a stub Cluster + patched Segment size.
        if (!layout.clusterInPrefix) {
            val patched = MatroskaAfrProbe.appendStubClusterForHeadProbe(
                file = tempFile,
                layout = layout,
                contentEnd = tempFile.length()
            )
            if (patched != null) {
                Log.d(TAG, "MKV sparse Tracks file has no Cluster; appended stub Cluster (length=$patched)")
            } else {
                Log.w(TAG, "MKV sparse Tracks stub Cluster patch failed")
            }
        }

        detectFrameRateFromLocalFile(
            context = context,
            file = tempFile,
            allowTimestampSampling = allowMkvLocalTimestampSampling(tempFile)
        )?.let { detection ->
            Log.d(TAG, "OkHttp AFR MKV Pass 2 (sparse Tracks) succeeded: FPS=${detection.snapped}")
            return detection
        }
    } finally {
        runCatching { peekFile.delete() }
    }
    return null
}
