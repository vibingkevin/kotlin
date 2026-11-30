package kdump

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

class ConcatenatedGzipTest {
    @Test
    fun inflatesEveryConcatenatedMember() {
        val concatenated = gzip("hello") + gzip("world")
        val inflated = ByteArrayOutputStream()
        ByteArrayInputStream(concatenated).maybeDecompress().use { input ->
            input.copyTo(inflated)
        }
        assertEquals("helloworld", inflated.toString(Charsets.UTF_8))
    }

    private fun gzip(text: String): ByteArray {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { gzip ->
            gzip.write(text.toByteArray(Charsets.UTF_8))
        }
        return output.toByteArray()
    }
}
