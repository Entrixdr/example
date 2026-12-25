package app.aisle.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

class GreyPictureTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test fun `rows that are longer than the picture is wide are cut to size`() {
        val light = ByteBuffer.wrap(bytes(1, 2, 3, 4, 99, 99, 5, 6, 7, 8, 99, 99, 9, 10, 11, 12, 99, 99, 13, 200, 15, 16))
        val grey = -128
        assertArrayEquals(
            bytes(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 200, 15, 16, grey, grey, grey, grey, grey, grey, grey, grey),
            greyPicture(light, rowStride = 6, width = 4, height = 4),
        )
        assertEquals("the camera's own place in it stays", 0, light.position())
    }

    @Test fun `an odd width or height still has room for colours`() {
        assertEquals(15 + 12, greyPicture(ByteBuffer.wrap(ByteArray(15)), rowStride = 5, width = 5, height = 3).size)
    }
}
