package com.mallstorm.cinemastudio

import org.junit.Assert.*
import org.junit.Test

class ArtNetTest {
    @Test fun packetUsesProtocolEndianUniverseAndDmxLength() {
        val levels=ByteArray(512);levels[0]=127;levels[511]=(-1).toByte()
        val packet=artDmx(0x1234,levels,17)
        assertEquals(530,packet.size)
        assertArrayEquals("Art-Net\u0000".toByteArray(),packet.copyOfRange(0,8))
        assertEquals(0x50,packet[9].toInt());assertEquals(14,packet[11].toInt())
        assertEquals(0x34,packet[14].toInt());assertEquals(0x12,packet[15].toInt())
        assertEquals(2,packet[16].toInt());assertEquals(0,packet[17].toInt())
        assertEquals(127,packet[18].toInt());assertEquals(-1,packet.last().toInt())
        assertThrows(IllegalArgumentException::class.java){artDmx(32768,levels)}
    }
}
