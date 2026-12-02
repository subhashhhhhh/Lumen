package com.subhashh.lumen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AiLabelTest {
    private fun bytes(text: String) = ("ÿØjunk" + text + "more").toByteArray(Charsets.ISO_8859_1)

    @Test fun xmpMadeWithAi() = assertNotNull(
        IptcLabel.of(bytes("""<Iptc4xmpExt:DigitalSourceType>http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia</Iptc4xmpExt:DigitalSourceType>"""))?.made,
    )

    @Test fun editedWithAi() {
        val info = IptcLabel.of(bytes("http://cv.iptc.org/newscodes/digitalsourcetype/compositeWithTrainedAlgorithmicMedia"))
        assertNull(info?.made)
        assertNotNull(info?.editedWithAi)
    }

    @Test fun cameraPhotoHasNone() = assertNull(IptcLabel.of(bytes("http://cv.iptc.org/newscodes/digitalsourcetype/computationalCapture")))

    @Test fun patternAtTheVeryEnd() = assertNotNull(IptcLabel.of("xxtrainedAlgorithmicMedia".toByteArray())?.made)

    @Test fun shorterThanThePattern() = assertNull(IptcLabel.of("trained".toByteArray()))

    @Test fun cborMapOfActions() {
        // {"actions": [{"action": "c2pa.created"}]}
        val cbor = byteArrayOf(0xA1.toByte()) + text("actions") + byteArrayOf(0x81.toByte(), 0xA1.toByte()) + text("action") + text("c2pa.created")
        val map = Cbor.decode(cbor) as Map<*, *>
        assertEquals("c2pa.created", ((map["actions"] as List<*>)[0] as Map<*, *>)["action"])
    }

    private fun text(s: String): ByteArray = byteArrayOf((0x60 + s.length).toByte()) + s.toByteArray()
}
