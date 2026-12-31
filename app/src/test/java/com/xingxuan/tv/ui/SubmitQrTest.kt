package com.xingxuan.tv.ui

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SubmitQrTest {
    @Test
    fun versionThreeHasFourClearModulesOnEverySide() {
        val matrix = encodeQrMatrix(SUBMIT_APP_URL)
        assertEquals(37, matrix.width)
        assertEquals(37, matrix.height)
        // The bounding box of all dark modules must leave the entire quiet zone white.
        assertArrayEquals(intArrayOf(4, 4, 29, 29), matrix.enclosingRectangle)
    }

    @Test
    fun scansAsTheExactSubmissionUrlAtTvScales() {
        assertEquals("https://tvbee.net/submit.html", SUBMIT_APP_URL)
        val matrix = encodeQrMatrix(SUBMIT_APP_URL)
        for (scale in listOf(4, 6, 9, 18)) {
            val side = matrix.width * scale
            val pixels = IntArray(side * side) { i ->
                if (matrix[i % side / scale, i / side / scale]) 0x000000 else 0xFFFFFF
            }
            val image = RGBLuminanceSource(side, side, pixels)
            val result = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(image)))
            assertEquals(SUBMIT_APP_URL, result.text)
            assertEquals("M", result.resultMetadata[ResultMetadataType.ERROR_CORRECTION_LEVEL])
        }
    }
}
