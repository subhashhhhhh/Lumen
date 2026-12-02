package com.subhashh.lumen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiLabelTest {
    private fun bytes(text: String) = ("ÿØjunk" + text + "more").toByteArray(Charsets.ISO_8859_1)

    @Test fun xmpMadeWithAi() = assertEquals(
        AiLabel.Made,
        AiLabel.of(bytes("""<Iptc4xmpExt:DigitalSourceType>http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia</Iptc4xmpExt:DigitalSourceType>""")),
    )

    @Test fun editedWithAi() = assertEquals(
        AiLabel.Edited,
        AiLabel.of(bytes("digitalSourceTypexAhttp://cv.iptc.org/newscodes/digitalsourcetype/compositeWithTrainedAlgorithmicMedia")),
    )

    @Test fun cameraPhotoHasNone() = assertNull(AiLabel.of(bytes("http://cv.iptc.org/newscodes/digitalsourcetype/computationalCapture")))

    @Test fun patternAtTheVeryEnd() = assertEquals(AiLabel.Made, AiLabel.of("xxtrainedAlgorithmicMedia".toByteArray()))

    @Test fun shorterThanThePattern() = assertNull(AiLabel.of("trained".toByteArray()))
}
