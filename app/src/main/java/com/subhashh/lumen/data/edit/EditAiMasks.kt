package com.subhashh.lumen.data.edit

import android.content.Context
import android.graphics.Bitmap
import com.subhashh.lumen.ai.Cutout
import com.subhashh.lumen.data.MediaItem

/** The model masks ([AiMasks]) an edit's masks need, made on the phone. */
object EditAiMasks {
    /** The photo is read this big for them (the models take less). */
    private const val ReadSide = 1024

    /** Whether [edit] has a mask that needs a model. */
    fun needed(edit: PhotoEdit): Boolean = edit.masks.any { it.usesSubjects }

    /** Whether the models [edit] needs are on the phone. */
    fun available(context: Context, edit: PhotoEdit): Boolean = !edit.masks.any { it.usesSubjects } || Cutout.available(context)

    /** [photo]'s (upright, any size) model masks; null if the model isn't there or fails. */
    suspend fun of(context: Context, photo: Bitmap): AiMasks? {
        val subjects = Cutout.subjects(context, photo) ?: return null
        return AiMasks(subjects.side, subjects.values)
    }

    /** [item]'s, read from the file; null when [edit] needs none or they can't be made. */
    suspend fun of(context: Context, item: MediaItem, edit: PhotoEdit): AiMasks? {
        if (!needed(edit)) return null
        val photo = PhotoEditSaver.decode(context, item, ReadSide) ?: return null
        return try { of(context, photo) } finally { photo.recycle() }
    }
}
