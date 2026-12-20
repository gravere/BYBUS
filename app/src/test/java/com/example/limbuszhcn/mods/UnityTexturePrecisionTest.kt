package com.example.limbuszhcn.mods

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Oracle vectors: independently decoded with Pillow BCn, not this decoder. */
class UnityTexturePrecisionTest {
    private fun hex(s:String)=s.chunked(2).map{it.toInt(16).toByte()}.toByteArray()
    @Test fun bc1ReplicatesLowEndpointBits() {
        assertArrayEquals(hex("212021ff000000ff161516ff0b0a0bff212021ff000000ff161516ff0b0a0bff212021ff000000ff161516ff0b0a0bff212021ff000000ff161516ff0b0a0bff"),
            UnityTexture.decodeDxt(hex("04210000e4e4e4e4"),4,4,1,false))
    }
    @Test fun bc1TransparentBranch() {
        assertArrayEquals(hex("101010ff848284ff4a494aff00000000101010ff848284ff4a494aff00000000101010ff848284ff4a494aff00000000101010ff848284ff4a494aff00000000"),
            UnityTexture.decodeDxt(hex("82101084e4e4e4e4"),4,4,1,false))
    }
    @Test fun bc3RetainsFourColorsWithAscendingEndpoints() {
        assertArrayEquals(hex("101010dc84828425363636c15d5c5da71010108d84828473363636595d5c5d3f101010dc84828425363636c15d5c5da71010108d84828473363636595d5c5d3f"),
            UnityTexture.decodeDxt(hex("dc2588c6fa88c6fa82101084e4e4e4e4"),4,4,1,true))
    }
    @Test fun bc3SixStepAlphaRetainsZeroAndFullAlpha() {
        assertArrayEquals(hex("94929425212021dc6d6c6d494746476e94929492212021b76d6c6d00474647ff94929425212021dc6d6c6d494746476e94929492212021b76d6c6d00474647ff"),
            UnityTexture.decodeDxt(hex("25dc88c6fa88c6fa92940421e4e4e4e4"),4,4,1,true))
    }
    @Test fun oddEdgesAndEveryMipRetainOrdering() {
        assertArrayEquals(hex("212021ff000000ff161516ff0b0a0bff101010ff212021ff000000ff161516ff0b0a0bff101010ff212021ff000000ff161516ff0b0a0bff101010ff212021ff000000ff161516ff0b0a0bff101010ffffffffff212021ffb5b4b5ff6b6a6bff000000ff848284ff101010ff848284ff101010ff949294ff"),
            UnityTexture.decodeDxt(hex("04210000e4e4e4e482101084e4e4e4e4ffff0421e4e4e4e40000ffffe4e4e4e410848210e4e4e4e492940421e4e4e4e4"),5,5,3,false))
    }
    @Test fun bc3BuffersDoNotLeakBetweenBlocks() {
        assertArrayEquals(hex("949294c8212021326d6c6db24746479d10101028848284f0363636505d5c5d7894929487212021726d6c6d5c47464747101010a0848284c8363636005d5c5dff949294c8212021326d6c6db24746479d10101028848284f0363636505d5c5d7894929487212021726d6c6d5c47464747101010a0848284c8363636005d5c5dff"),
            UnityTexture.decodeDxt(hex("c83288c6fa88c6fa92940421e4e4e4e428f088c6fa88c6fa82101084e4e4e4e4"),8,4,1,true))
    }
    @Test fun rejectsMissingAndTrailingBlocks() {
        assertThrows(IllegalArgumentException::class.java) { UnityTexture.decodeDxt(ByteArray(7),4,4,1,false) }
        assertThrows(IllegalArgumentException::class.java) { UnityTexture.decodeDxt(ByteArray(9),4,4,1,false) }
        assertThrows(IllegalArgumentException::class.java) { UnityTexture.decodeDxt(ByteArray(15),4,4,1,true) }
        assertThrows(IllegalArgumentException::class.java) { UnityTexture.decodeDxt(ByteArray(17),4,4,1,true) }
    }
    @Test fun rejectsInvalidDimensionsAndMipCounts() {
        assertThrows(IllegalArgumentException::class.java) { UnityTexture.decodeDxt(ByteArray(8),0,4,1,false) }
        assertThrows(IllegalArgumentException::class.java) { UnityTexture.decodeDxt(ByteArray(8),4,8193,1,false) }
        assertThrows(IllegalArgumentException::class.java) { UnityTexture.decodeDxt(ByteArray(8),4,4,0,false) }
        assertThrows(IllegalArgumentException::class.java) { UnityTexture.decodeDxt(ByteArray(8),4,4,15,false) }
    }
}
