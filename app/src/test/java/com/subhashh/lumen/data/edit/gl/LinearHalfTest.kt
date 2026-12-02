package com.subhashh.lumen.data.edit.gl

import android.graphics.Bitmap
import android.graphics.ColorSpace
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** A developed RAW (linear half floats) is uploaded as linear; everything else as sRGB (c027d52). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LinearHalfTest {

    private fun bitmap(config: Bitmap.Config, space: ColorSpace.Named) =
        Bitmap.createBitmap(4, 4, config, true, ColorSpace.get(space))

    @Test
    fun onlyLinearHalfFloatsCount() {
        assertTrue(EditProgram.isLinearHalf(bitmap(Bitmap.Config.RGBA_F16, ColorSpace.Named.LINEAR_EXTENDED_SRGB)))
        assertTrue(EditProgram.isLinearHalf(bitmap(Bitmap.Config.RGBA_F16, ColorSpace.Named.LINEAR_SRGB)))
        assertFalse("half floats in sRGB", EditProgram.isLinearHalf(bitmap(Bitmap.Config.RGBA_F16, ColorSpace.Named.EXTENDED_SRGB)))
        assertFalse("half floats in Display P3", EditProgram.isLinearHalf(bitmap(Bitmap.Config.RGBA_F16, ColorSpace.Named.DISPLAY_P3)))
        assertFalse("an ordinary photo", EditProgram.isLinearHalf(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)))
    }
}
