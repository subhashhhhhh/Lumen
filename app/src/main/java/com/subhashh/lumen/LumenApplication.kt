package com.subhashh.lumen

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.imageDecoderEnabled
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.gif.AnimatedImageDecoder
import coil3.request.Options
import com.github.awxkee.avifcoil.decoder.HeifDecoder
import com.github.awxkee.avifcoil.decoder.animation.AnimatedAvifDecoder
import com.awxkee.jxlcoder.coil.JxlDecoder
import coil3.svg.SvgDecoder
import coil3.video.VideoFrameDecoder
import com.subhashh.lumen.data.GridThumbnailFetcher
import com.subhashh.lumen.data.MediaThumbnailFetcher
import com.subhashh.lumen.data.RawStillDecoder
import com.subhashh.lumen.ui.AppLock
import androidx.work.WorkManager
import com.subhashh.lumen.ai.LumenAi
import com.subhashh.lumen.ai.SmartIndex
import com.subhashh.lumen.data.AiHost
import com.subhashh.lumen.data.LumenPrefs
import com.subhashh.lumen.data.vault.VaultFetcher

/** App-wide image loader, shared by the main app and the viewer other apps open. */
class LumenApplication : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        // Before anything else, in every process: Lumen AI's jobs and its GPU check look it up.
        LumenAi.install(AiHost(this))
        // Smart Search's GPU check runs in its own process; it needs none of the app's setup.
        if (getProcessName() != packageName) return
        // A restore staged before the restart goes in now, before any database is opened.
        val restoredFavorites = com.subhashh.lumen.data.backup.RestoreStaging.apply(this)
        AppLock.install(this)
        // A photo whose edit or rotation was cut off part-way (Lumen killed, phone off) gets its
        // old contents back. Off the main thread: it may write a file.
        Thread({ com.subhashh.lumen.data.edit.SafeOverwrite.recover(this) }, "SafeOverwrite").start()
        val prefs = LumenPrefs(this)
        if (restoredFavorites.isNotEmpty()) prefs.pendingFavorites = restoredFavorites
        if (!prefs.aiMoved) {
            // The download queue and video-text version used to live in Lumen's own settings.
            LumenAi.adoptState(this, prefs.legacyModelQueue, prefs.legacyTextVideoVersion)
            // Work queued before the move names classes that no longer exist: queue it afresh.
            WorkManager.getInstance(this).cancelAllWork()
            prefs.aiMoved = true
            SmartIndex.schedule(this, replace = true)
        } else {
            // Keeps Smart Search's background indexing queued (no-op until a model is downloaded).
            SmartIndex.schedule(this)
        }
        // Automatic backups stay queued as Settings has them (none until a backup is set up).
        com.subhashh.lumen.data.backup.BackupSchedule.apply(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            // Platform ImageDecoder handles AVIF/HEIF, which BitmapFactory can't on every device.
            .imageDecoderEnabled(true)
            .components {
                add(MediaThumbnailFetcher.Factory())
                // Encrypted Hidden items: decrypted in memory, only while the vault is open.
                add(VaultFetcher.Factory())
                add(VaultFetcher.UriFactory())
                add(GridThumbnailFetcher.Factory(context))
                add(VideoFrameDecoder.Factory())
                // AVIF through bundled libavif + dav1d, not the phone's codec: on some phones
                // (the owner's Motorola) the platform AV1 decoder can't get output buffers and
                // every AVIF comes out blank. HEIC stays on the platform decoder, which works.
                add(AvifOnly(AnimatedAvifDecoder.Factory()))
                add(AvifOnly(HeifDecoder.Factory()))
                // JPEG XL: Android has no decoder for it. Picks its files by their first bytes, so
                // it works whatever type the phone gave them. Animated ones show their first frame.
                add(JxlDecoder.Factory())
                // Camera RAW: Android's decoder leaves portraits on their side.
                add(RawStillDecoder.Factory())
                add(SvgDecoder.Factory())
                // Animated GIF, WebP, AVIF and HEIF play in the viewer. Grid cells stay still:
                // they come from GridThumbnail's cached stills, not through this decoder.
                add(AnimatedImageDecoder.Factory())
            }
            .build()
}

/** Hands only AVIF files to [inner]; everything else goes to the next decoder. */
private class AvifOnly(private val inner: Decoder.Factory) : Decoder.Factory {
    override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? =
        if (result.mimeType == "image/avif") inner.create(result, options, imageLoader) else null
}
