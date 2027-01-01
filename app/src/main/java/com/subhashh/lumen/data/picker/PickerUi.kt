package com.subhashh.lumen.data.picker

import android.content.Context
import android.content.Intent
import android.provider.MediaStore

/** Which of Android's two photo pickers this phone uses. */
internal object PickerUi {
    /**
     * The newer one is an app of its own ("…photopicker") with People and search; the older one is part of
     * MediaProvider ("…providers.media.module") and knows albums only.
     */
    fun hasCategories(context: Context): Boolean {
        val picker = Intent(MediaStore.ACTION_PICK_IMAGES).resolveActivity(context.packageManager) ?: return false
        return picker.packageName.endsWith(".photopicker")
    }
}
