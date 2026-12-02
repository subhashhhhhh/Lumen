package com.subhashh.lumen.ui.viewer

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ChunkIndex
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import com.subhashh.lumen.data.FragmentedMp4

/**
 * Media3's usual extractors, except that a fragmented MP4 Media3 can't seek in (no `sidx`, so
 * screen recordings that last "0 s") gets a seek point at each fragment, read by [FragmentedMp4].
 * Media3 then shows its length and the seek bar works.
 */
@UnstableApi
internal class SeekableFragmentsFactory(private val context: Context) : ExtractorsFactory {
    private val default = DefaultExtractorsFactory()

    override fun createExtractors(): Array<Extractor> = default.createExtractors()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        default.createExtractors(uri, responseHeaders).map { extractor ->
            // Media3 may wrap its extractors (subtitles), so look underneath.
            if (extractor.underlyingImplementation is FragmentedMp4Extractor && uri.scheme == "content") Seekable(extractor, context.applicationContext, uri) else extractor
        }.toTypedArray()

    private class Seekable(private val inner: Extractor, private val context: Context, private val uri: Uri) : Extractor {
        override fun sniff(input: ExtractorInput) = inner.sniff(input)
        override fun read(input: ExtractorInput, seekPosition: PositionHolder) = inner.read(input, seekPosition)
        override fun seek(position: Long, timeUs: Long) = inner.seek(position, timeUs)
        override fun release() = inner.release()
        override fun getUnderlyingImplementation(): Extractor = inner

        override fun init(output: ExtractorOutput) = inner.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = output.track(id, type)
            override fun endTracks() = output.endTracks()
            override fun seekMap(seekMap: SeekMap) {
                // Called on the loading thread, once: reading the fragments there is fine. Media3
                // reads `mfra` (MfraSeekMap) but leaves the length unknown, so that one is replaced too.
                val index = if (seekMap.isSeekable && seekMap.durationUs > 0) null else FragmentedMp4.index(context, uri)
                output.seekMap(index?.let(::chunks) ?: seekMap)
            }
        })

        private fun chunks(index: FragmentedMp4.Index): ChunkIndex {
            val n = index.offsets.size
            val endUs = index.durationMs * 1000
            val durations = LongArray(n) { i -> (if (i + 1 < n) index.timesUs[i + 1] else maxOf(endUs, index.timesUs[i])) - index.timesUs[i] }
            // Sizes only feed ChunkIndex's own lookups; seeking uses offsets and times.
            val sizes = IntArray(n) { i -> if (i + 1 < n) (index.offsets[i + 1] - index.offsets[i]).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else 0 }
            return ChunkIndex(sizes, index.offsets, durations, index.timesUs)
        }
    }
}
