package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebDavSecretTest {
    @Test
    fun roundTripKeepsPlainText() {
        val plain = "p@ss:word/with=chars空格"
        assertEquals(plain, WebDavSecret.decode(WebDavSecret.encode(plain)))
    }

    @Test
    fun legacyCipherTextIsNotDecoded() {
        assertNull(WebDavSecret.decode("INvLZ9WB4jEhNt5k:JM91KNWsCSMrqh1k89N9B+23xJRaehdx"))
    }

    @Test
    fun emptyPasswordRoundTrips() {
        assertEquals("", WebDavSecret.decode(WebDavSecret.encode("")))
    }
}
