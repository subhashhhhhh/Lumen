package com.subhashh.lumen.data.edit

import android.content.Context
import android.graphics.Bitmap
import com.subhashh.lumen.ai.Cutout
import com.subhashh.lumen.data.MediaItem

/** The model masks ([AiMasks]) an edit's masks need, made on the phone: Cutout's subjects, the sky. */
object EditAiMasks {
    /** The photo is read this big for them (the models take less). */
    private const val ReadSide = 1024

    /** Whether [edit] has a mask that needs a model. */
    fun needed(edit: PhotoEdit): Boolean = edit.masks.any { it.usesSubjects || it.usesSky }

    /** Whether [masks] has everything [edit] needs. */
    fun complete(masks: AiMasks?, edit: PhotoEdit): Boolean =
        (!edit.masks.any { it.usesSubjects } || masks?.subjects != null) && (!edit.masks.any { it.usesSky } || masks?.skies != null)

    /**
     * [photo]'s (upright, any size) model masks for [edit]; those already in [previous] are kept,
     * not made again. Null if none can be made (models missing or failing).
     */
    suspend fun of(context: Context, photo: Bitmap, edit: PhotoEdit, previous: AiMasks? = null): AiMasks? {
        val subjects = previous?.subjects?.let { previous.side to it }
            ?: if (edit.masks.any { it.usesSubjects } && Cutout.available(context)) Cutout.subjects(context, photo)?.let { it.side to it.values } else null
        val sky = previous?.skies?.let { previous.side to it }
            ?: if (edit.masks.any { it.usesSky }) SkyModel.mask(context, photo)?.let { SkyModel.Side to it } else null
        return AiMasks.of(subjects, sky)
    }

    /** [item]'s, read from the file; null when [edit] needs none or they can't be made. */
    suspend fun of(context: Context, item: MediaItem, edit: PhotoEdit): AiMasks? {
        if (!needed(edit)) return null
        val photo = PhotoEditSaver.decode(context, item, ReadSide) ?: return null
        return try { of(context, photo, edit) } finally { photo.recycle() }
    }
}
