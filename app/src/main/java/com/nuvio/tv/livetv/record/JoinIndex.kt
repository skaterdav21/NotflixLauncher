package com.nuvio.tv.livetv.record

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/**
 * Where each piece of a recording ended up, once the pieces are joined into one file.
 *
 * The playlist keeps naming the pieces (`seg0.ts`, `seg1.ts`…), so the player and the recordings
 * server look a piece up here and read its part of the joined file. Nothing else has to know a
 * recording is one file instead of a folder of pieces.
 *
 * A recording is only joined when its pieces can simply be put end to end: plain TS pieces of one
 * stream. Anything else (separate picture and sound, fMP4 pieces) is left as pieces, and the
 * decision is written down so it's made once.
 *
 * The index is text, one item per line, tab separated:
 *   NUVIO-JOIN 1
 *   M  JOIN | PIECES              (missing until the first pieces show which it is)
 *   B  <name>                     (the joined file's name, without ".ts")
 *   F  <no> <0|1 done> <path>     (one joined file; a second after 4 GB)
 *   P  <piece> <no> <offset> <length>
 *
 * Pieces are appended, so a join that stops part way only ever loses the piece it was on.
 */
internal class JoinIndex private constructor(
    val mode: Mode?,
    /** The joined file's name without ".ts", so a second part keeps the same name. */
    val base: String?,
    val files: List<JoinFile>,
    val pieces: Map<String, JoinPiece>
) {
    enum class Mode { JOIN, PIECES }

    data class JoinFile(val no: Int, val done: Boolean, val path: String)
    data class JoinPiece(val name: String, val file: Int, val offset: Long, val length: Long)

    fun file(no: Int): JoinFile? = files.firstOrNull { it.no == no }

    /** How far file [no] has been written: its pieces end to end. */
    fun lengthOf(no: Int): Long = pieces.values.filter { it.file == no }.maxOfOrNull { it.offset + it.length } ?: 0L

    /** The file new pieces go into: the newest one not finished. */
    val current: JoinFile? get() = files.filter { !it.done }.maxByOrNull { it.no }

    companion object {
        const val NAME = "join.idx"

        /** Written once every piece is in: a folder can be checked without reading the index. */
        const val DONE_NAME = "join.ok"

        private const val HEADER = "NUVIO-JOIN 1"

        /** Pieces larger than this can't be appended to one file on many USB drives (FAT32). */
        private const val FOUR_GB = 0xFFFFFFFFL

        fun exists(dir: File): Boolean = File(dir, NAME).isFile
        fun finished(dir: File): Boolean = File(dir, DONE_NAME).isFile

        /** Starts an index for a new recording; it becomes JOIN or PIECES once pieces are in. */
        fun start(dir: File) {
            if (exists(dir)) return
            runCatching {
                dir.mkdirs()
                File(dir, NAME).writeText("$HEADER\n")
            }
        }

        fun read(dir: File): JoinIndex? = runCatching { parse(File(dir, NAME).readLines()) }.getOrNull()

        fun parse(lines: List<String>): JoinIndex? {
            if (lines.firstOrNull()?.trim() != HEADER) return null
            var mode: Mode? = null
            var base: String? = null
            val files = LinkedHashMap<Int, JoinFile>()
            val pieces = LinkedHashMap<String, JoinPiece>()
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                when (f.getOrNull(0)) {
                    "M" -> mode = runCatching { Mode.valueOf(f[1]) }.getOrNull()
                    "B" -> base = f.drop(1).joinToString("\t").ifBlank { null }
                    "F" -> if (f.size >= 4) f[1].toIntOrNull()?.let { no ->
                        files[no] = JoinFile(no, f[2] == "1", f.drop(3).joinToString("\t"))
                    }
                    "P" -> if (f.size >= 5) {
                        val no = f[2].toIntOrNull(); val off = f[3].toLongOrNull(); val len = f[4].toLongOrNull()
                        if (no != null && off != null && len != null) pieces[f[1]] = JoinPiece(f[1], no, off, len)
                    }
                }
            }
            return JoinIndex(mode, base, files.values.toList(), pieces)
        }

        /** Rewrites the whole index (its mode or files changed). */
        fun write(dir: File, mode: Mode?, base: String?, files: List<JoinFile>, pieces: Collection<JoinPiece>) {
            val out = StringBuilder(HEADER).append('\n')
            mode?.let { out.append("M\t").append(it.name).append('\n') }
            base?.let { out.append("B\t").append(it).append('\n') }
            files.forEach { f ->
                out.append("F\t").append(f.no).append('\t').append(if (f.done) "1" else "0")
                    .append('\t').append(f.path).append('\n')
            }
            pieces.forEach { out.append(pieceLine(it)) }
            writeAtomically(File(dir, NAME), out.toString())
        }

        /** Appends one joined piece, so a long recording never rewrites the index. */
        fun addPiece(dir: File, p: JoinPiece) {
            runCatching { FileOutputStream(File(dir, NAME), true).use { it.write(pieceLine(p).toByteArray()) } }
        }

        private fun pieceLine(p: JoinPiece) = "P\t${p.name}\t${p.file}\t${p.offset}\t${p.length}\n"

        private fun writeAtomically(file: File, text: String) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
        }

        // ── Joining ─────────────────────────────────────────────────────────────────────

        /**
         * Decides once, from the first pieces, whether the recording can be joined: plain TS of
         * one stream, put end to end. Anything else is kept as pieces and says so.
         */
        fun decide(dir: File, rec: LiveTvRecording): JoinIndex? {
            val idx = read(dir) ?: return null
            if (idx.mode != null) return idx
            val names = playlistOrder(dir)
            if (names.isEmpty()) return idx
            val playlist = File(dir, "index.m3u8")
            val text = runCatching { playlist.readText() }.getOrDefault("")
            // A master (picture and sound apart) or fMP4 can't be put end to end.
            val plainTs = !text.contains("#EXT-X-STREAM-INF") && !text.contains("#EXT-X-MAP") &&
                names.all { it.endsWith(".ts", ignoreCase = true) } &&
                runCatching { File(dir, names.first()).inputStream().use { it.read() } == 0x47 }.getOrDefault(false)
            return if (!plainTs) {
                write(dir, Mode.PIECES, null, emptyList(), emptyList())
                read(dir)
            } else {
                val base = RecordingNames.baseName(rec)
                val path = RecordingNames.fileName(base, 1) + RecordingNames.IN_PROGRESS
                write(dir, Mode.JOIN, base, listOf(JoinFile(1, false, path)), emptyList())
                read(dir)
            }
        }

        /**
         * Appends every finished piece, in playlist order, onto the end of the joined file and
         * removes it. Stops at the first piece that isn't complete yet, so the order is never
         * wrong and a piece can't be half-read.
         *
         * Returns the index as it now stands.
         */
        fun join(dir: File, start: JoinIndex, advice: String? = null): JoinIndex {
            var idx = start
            if (idx.mode != Mode.JOIN) return idx
            var cur = idx.current ?: return idx
            var length = idx.lengthOf(cur.no)
            for (name in playlistOrder(dir)) {
                if (name in idx.pieces) continue
                val piece = File(dir, name)
                if (!piece.isFile) break
                val size = piece.length()
                if (size <= 0L) break
                try {
                    append(dir, cur, length, piece)
                } catch (e: Exception) {
                    // Some drives can't hold a file past 4 GB: carry on in a second one.
                    if (length > 0 && length + size > FOUR_GB) {
                        runCatching { trim(dir, cur, length) }
                        val no = idx.files.size + 1
                        val next = JoinFile(
                            no, false,
                            RecordingNames.fileName(idx.base ?: "Recording", no) + RecordingNames.IN_PROGRESS
                        )
                        write(dir, idx.mode, idx.base, idx.files + next, idx.pieces.values)
                        idx = read(dir) ?: return idx
                        cur = next
                        length = 0L
                        append(dir, cur, length, piece)
                    } else throw e
                }
                addPiece(dir, JoinPiece(name, cur.no, length, size))
                length += size
                // Only now that the bytes are safely in the joined file.
                runCatching { piece.delete() }
            }
            return read(dir) ?: idx
        }

        private fun append(dir: File, file: JoinFile, offset: Long, piece: File) {
            RandomAccessFile(File(dir, file.path), "rw").use { raf ->
                raf.seek(offset)
                piece.inputStream().use { input ->
                    val buf = ByteArray(1 shl 20)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        raf.write(buf, 0, n)
                    }
                }
                if (raf.length() < offset + piece.length()) throw java.io.IOException("the joined file came out short")
            }
        }

        /** Cuts off anything past [length], left by a join that stopped part way. */
        private fun trim(dir: File, file: JoinFile, length: Long) {
            RandomAccessFile(File(dir, file.path), "rw").use { if (it.length() != length) it.setLength(length) }
        }

        /**
         * Every piece is in: the joined file takes its final name and the folder is marked done.
         * Safe to call again; a recording that is still being made is left alone.
         */
        fun finish(dir: File, rec: LiveTvRecording, idx: JoinIndex? = read(dir)): JoinIndex? {
            if (idx == null) return null
            if (finished(dir)) return idx
            if (rec.isRecording) return idx
            when (idx.mode) {
                // Nothing was recorded.
                null -> {
                    if (playlistOrder(dir).isEmpty()) markDone(dir)
                    return idx
                }
                Mode.PIECES -> { markDone(dir); return idx }
                Mode.JOIN -> Unit
            }
            // A piece the playlist names that is still here hasn't gone in yet.
            if (playlistOrder(dir).any { it !in idx.pieces && File(dir, it).isFile }) return idx
            val files = idx.files.filter { f -> f.done || idx.pieces.values.any { it.file == f.no } }.map { f ->
                if (f.done) return@map f
                trim(dir, f, idx.lengthOf(f.no))
                val wanted = f.path.removeSuffix(RecordingNames.IN_PROGRESS)
                val finalPath = unique(dir, wanted)
                if (!File(dir, f.path).renameTo(File(dir, finalPath))) throw java.io.IOException("couldn't name the joined file")
                f.copy(done = true, path = finalPath)
            }
            write(dir, idx.mode, idx.base, files, idx.pieces.values)
            // Left-overs: an index and the joined file are all this folder needs now.
            val keep = files.map { it.path }.toSet()
            dir.listFiles()?.filter { it.isFile && it.name !in keep && !isMeta(it) }?.forEach { runCatching { it.delete() } }
            // The joined file plays through a one-entry VOD playlist, not as a bare .ts. A raw
            // MPEG-TS gives a player no duration and no seek map, so it plays but cannot be
            // scrubbed; a playlist that says VOD, names the file and marks ENDLIST tells it both.
            // This is how the desktop app's recordings play and seek.
            files.firstOrNull()?.let { writeVodPlaylist(dir, it.path, rec.durationSec) }
            markDone(dir)
            return read(dir)
        }

        /**
         * The one-entry VOD playlist for a joined recording's file: the text written both on this
         * device and on a share, so a recording plays and seeks wherever it is kept.
         */
        fun vodPlaylistText(mediaName: String, durationSec: Double): String {
            val seconds = durationSec.coerceAtLeast(0.0)
            // HLS counts the target duration in whole seconds, rounded up.
            val target = kotlin.math.ceil(seconds).toInt().coerceAtLeast(1)
            return buildString {
                appendLine("#EXTM3U")
                appendLine("#EXT-X-VERSION:6")
                appendLine("#EXT-X-TARGETDURATION:$target")
                appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
                appendLine("#EXTINF:${String.format(java.util.Locale.US, "%.3f", seconds)},")
                appendLine(mediaName)
                appendLine("#EXT-X-ENDLIST")
            }
        }

        /**
         * A one-entry media playlist naming the recording's one file.
         *
         * [EXT-X-TARGETDURATION] is the recording's whole length, and `#EXT-X-ENDLIST` marks it
         * finished so nothing treats it as a live stream still growing. Without these the player
         * has no length to seek within.
         */
        private fun writeVodPlaylist(dir: File, mediaName: String, durationSec: Double) {
            writeAtomically(File(dir, "index.m3u8"), vodPlaylistText(mediaName, durationSec))
        }

        /** Writes the VOD playlist for a recording that was joined before this was recorded. */
        fun rewritePlaylist(dir: File, durationSec: Double): Boolean {
            val idx = read(dir) ?: return false
            if (idx.mode != Mode.JOIN) return false
            val file = idx.files.firstOrNull { it.done }?.path ?: idx.files.firstOrNull()?.path ?: return false
            if (!File(dir, file).isFile) return false
            // Only when the playlist still names pieces: one that already points at the file is
            // left alone, so this can run on every start.
            val current = runCatching { File(dir, "index.m3u8").readText() }.getOrDefault("")
            if (current.contains(file) && current.contains("#EXT-X-ENDLIST")) return false
            writeVodPlaylist(dir, file, durationSec)
            return true
        }

        /** "Name.ts", with " (2)" added when that name is already in the folder. */
        private fun unique(dir: File, wanted: String): String {
            if (!File(dir, wanted).exists()) return wanted
            val stem = wanted.removeSuffix(".ts")
            var n = 2
            while (File(dir, "$stem ($n).ts").exists()) n++
            return "$stem ($n).ts"
        }

        private fun markDone(dir: File) {
            runCatching { File(dir, DONE_NAME).writeText("") }
        }

        /** A recording's metadata and joined files: everything a folder needs, besides pieces. */
        fun isMeta(f: File): Boolean =
            f.name == "info.json" || f.name == NAME || f.name == DONE_NAME ||
                f.name.endsWith(".m3u8") || f.name.endsWith(".tmp") || f.name.endsWith(".part") ||
                f.name.endsWith(".idx.tmp")

        /** The pieces index.m3u8 lists, in order. */
        fun playlistOrder(dir: File): List<String> =
            runCatching { File(dir, "index.m3u8").readLines() }.getOrDefault(emptyList())
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") && !it.contains('/') && !it.endsWith(".m3u8") }
    }
}

/**
 * Looks a recording's piece up for the recordings server once it is inside the joined file
 * instead of being a file of its own, so the playlist keeps working while recording.
 */
internal object RecordingPieces {

    /** Where a piece is: all of it, or the given part of it. */
    data class Part(val file: File, val offset: Long, val length: Long)

    private data class Cached(val modified: Long, val size: Long, val index: JoinIndex)
    private val cache = ConcurrentHashMap<String, Cached>()

    private fun index(dir: File): JoinIndex? {
        val f = File(dir, JoinIndex.NAME)
        if (!f.isFile) return null
        val key = dir.absolutePath
        val modified = f.lastModified(); val size = f.length()
        cache[key]?.takeIf { it.modified == modified && it.size == size }?.let { return it.index }
        val idx = JoinIndex.read(dir) ?: return null
        cache[key] = Cached(modified, size, idx)
        return idx
    }

    /**
     * The part of the joined file holding piece [name], or null when it isn't joined (a piece
     * still on its own, or a recording kept as pieces).
     */
    fun find(dir: File, name: String): Part? {
        val idx = index(dir) ?: return null
        if (idx.mode != JoinIndex.Mode.JOIN) return null
        // Only pieces the index knows: index.m3u8 and info.json are files of their own.
        val piece = idx.pieces[name] ?: return null
        val file = idx.file(piece.file) ?: return null
        if (piece.length <= 0L) return null
        // Not renamed yet: the name in the index is the one being written.
        val joined = File(dir, file.path)
        if (!joined.isFile) return null
        return Part(joined, piece.offset, piece.length)
    }
}
