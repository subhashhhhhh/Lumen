package com.subhashh.lumen.data

import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/**
 * Fragmented MP4s whose header says they last 0 s (screen recorders that write fragments as
 * they go, with no `sidx` or `mehd`). Android's readers find no length and Media3 can't seek in
 * them, so Lumen reads the fragments itself: the length is the sum of every fragment's sample
 * durations (longest track wins), and each fragment's start makes a seek point. Reads only box
 * headers and the `moov`/`moof` boxes, not the media.
 */
internal object FragmentedMp4 {
    private class Track(var timescale: Long = 0, var defaultDuration: Long = 0, var total: Long = 0)

    /** A fragmented MP4's length, and where each fragment starts: byte [offsets] at [timesUs]. */
    class Index(val durationMs: Long, val offsets: LongArray, val timesUs: LongArray)

    /** [durationMs] of the file at [uri]. */
    fun durationMs(context: android.content.Context, uri: android.net.Uri): Long? = index(context, uri)?.durationMs

    /** [index] of the file at [uri]; null if it can't be opened as a file (vault videos). */
    fun index(context: android.content.Context, uri: android.net.Uri): Index? = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
            java.io.FileInputStream(fd.fileDescriptor).channel.use { index(it) }
        }
    }.getOrNull()

    /** The length in ms, or null if this isn't a fragmented MP4 with sample durations. */
    fun durationMs(channel: SeekableByteChannel): Long? = index(channel)?.durationMs

    /** The fragments of the MP4 in [channel], or null if it isn't a fragmented MP4 with sample durations. */
    fun index(channel: SeekableByteChannel): Index? = runCatching {
        val tracks = HashMap<Long, Track>()
        var position = 0L
        val end = channel.size()
        val header = ByteBuffer.allocate(16)
        val offsets = ArrayList<Long>()
        val times = ArrayList<Long>()
        while (position + 8 <= end) {
            header.clear().limit(8)
            channel.position(position)
            if (channel.read(header) < 8) break
            header.flip()
            var size = header.int.toLong() and 0xFFFFFFFFL
            val type = header.int
            var headerSize = 8
            if (size == 1L) {
                header.clear().limit(8)
                if (channel.read(header) < 8) break
                header.flip()
                size = header.long
                headerSize = 16
            } else if (size == 0L) {
                size = end - position
            }
            if (size < headerSize) break
            if (type == Moov || type == Moof) {
                if (size > MaxBox) return@runCatching null
                val body = ByteBuffer.allocate((size - headerSize).toInt())
                channel.position(position + headerSize)
                while (body.hasRemaining() && channel.read(body) > 0) Unit
                body.flip()
                if (type == Moov) {
                    readMoov(body, tracks)
                } else {
                    val start = readMoof(body, tracks)
                    if (start != null && (times.isEmpty() || start > times.last())) {
                        offsets += position
                        times += start
                    }
                }
            }
            position += size
        }
        if (offsets.isEmpty()) return@runCatching null
        val ms = tracks.values.filter { it.timescale > 0 && it.total > 0 }.maxOfOrNull { it.total * 1000 / it.timescale } ?: return@runCatching null
        Index(ms, offsets.toLongArray(), times.toLongArray())
    }.getOrNull()

    /** Calls [each] with (type, body) for the boxes inside [buffer]. */
    private inline fun boxes(buffer: ByteBuffer, each: (Int, ByteBuffer) -> Unit) {
        while (buffer.remaining() >= 8) {
            val start = buffer.position()
            var size = buffer.int.toLong() and 0xFFFFFFFFL
            val type = buffer.int
            if (size == 1L) size = buffer.long
            else if (size == 0L) size = (buffer.limit() - start).toLong()
            val bodyStart = buffer.position()
            val boxEnd = start + size
            if (size < bodyStart - start || boxEnd > buffer.limit()) return
            val body = buffer.duplicate().also { it.position(bodyStart); it.limit(boxEnd.toInt()) }.slice()
            each(type, body)
            buffer.position(boxEnd.toInt())
        }
    }

    private fun readMoov(moov: ByteBuffer, tracks: HashMap<Long, Track>) = boxes(moov) { type, body ->
        when (type) {
            Trak -> {
                var id = -1L
                var timescale = 0L
                boxes(body) { t, b ->
                    when (t) {
                        Tkhd -> { val version = b.get().toInt(); b.position(4 + if (version == 1) 16 else 8); id = b.int.toLong() and 0xFFFFFFFFL }
                        Mdia -> boxes(b) { t2, b2 ->
                            if (t2 == Mdhd) { val version = b2.get().toInt(); b2.position(4 + if (version == 1) 16 else 8); timescale = b2.int.toLong() and 0xFFFFFFFFL }
                        }
                    }
                }
                if (id >= 0) tracks.getOrPut(id) { Track() }.timescale = timescale
            }
            Mvex -> boxes(body) { t, b ->
                if (t == Trex) {
                    b.position(4)
                    val id = b.int.toLong() and 0xFFFFFFFFL
                    b.int // default sample description index
                    tracks.getOrPut(id) { Track() }.defaultDuration = b.int.toLong() and 0xFFFFFFFFL
                }
            }
        }
    }

    /** Adds a `moof`'s sample durations to [tracks]; returns when it starts (µs, earliest track). */
    private fun readMoof(moof: ByteBuffer, tracks: HashMap<Long, Track>): Long? {
        var start: Long? = null
        boxes(moof) { type, traf ->
            if (type != Traf) return@boxes
            readTraf(traf, tracks)?.let { start = minOf(start ?: it, it) }
        }
        return start
    }

    /** Adds a `traf`'s sample durations to its track; returns when it starts, in µs. */
    private fun readTraf(traf: ByteBuffer, tracks: HashMap<Long, Track>): Long? {
        var track: Track? = null
        var defaultDuration = 0L
        var decodeTime: Long? = null
        var before = 0L
        boxes(traf) { t, b ->
            when (t) {
                Tfhd -> {
                    val flags = b.int and 0xFFFFFF
                    val id = b.int.toLong() and 0xFFFFFFFFL
                    track = tracks.getOrPut(id) { Track() }
                    defaultDuration = track!!.defaultDuration
                    before = track!!.total
                    if (flags and 0x01 != 0) b.long // base data offset
                    if (flags and 0x02 != 0) b.int // sample description index
                    if (flags and 0x08 != 0) defaultDuration = b.int.toLong() and 0xFFFFFFFFL
                }
                Tfdt -> {
                    val version = b.get().toInt()
                    b.position(4)
                    decodeTime = if (version == 1) b.long else b.int.toLong() and 0xFFFFFFFFL
                }
                Trun -> {
                    val current = track ?: return@boxes
                    val flags = b.int and 0xFFFFFF
                    val count = b.int.toLong() and 0xFFFFFFFFL
                    if (flags and 0x001 != 0) b.int // data offset
                    if (flags and 0x004 != 0) b.int // first sample flags
                    if (flags and 0x100 == 0) {
                        current.total += count * defaultDuration
                    } else {
                        val skip = 4 * ((if (flags and 0x200 != 0) 1 else 0) + (if (flags and 0x400 != 0) 1 else 0) + (if (flags and 0x800 != 0) 1 else 0))
                        for (i in 0 until count) {
                            current.total += b.int.toLong() and 0xFFFFFFFFL
                            b.position(b.position() + skip)
                        }
                    }
                }
            }
        }
        val current = track ?: return null
        if (current.timescale <= 0) return null
        return (decodeTime ?: before) * 1_000_000 / current.timescale
    }

    private fun fourCc(s: String) = s.fold(0) { acc, c -> (acc shl 8) or c.code }
    private val Moov = fourCc("moov")
    private val Moof = fourCc("moof")
    private val Trak = fourCc("trak")
    private val Tkhd = fourCc("tkhd")
    private val Mdia = fourCc("mdia")
    private val Mdhd = fourCc("mdhd")
    private val Mvex = fourCc("mvex")
    private val Trex = fourCc("trex")
    private val Traf = fourCc("traf")
    private val Tfhd = fourCc("tfhd")
    private val Trun = fourCc("trun")
    private val Tfdt = fourCc("tfdt")

    /** A `moov` or `moof` bigger than this isn't read (they're kilobytes; this guards memory). */
    private const val MaxBox = 32L shl 20
}
