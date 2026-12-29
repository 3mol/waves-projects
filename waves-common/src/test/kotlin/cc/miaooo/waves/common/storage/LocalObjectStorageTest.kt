package cc.miaooo.waves.common.storage

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.nio.file.Path

class LocalObjectStorageTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `put head get range and delete round trip`() {
        val storage = LocalObjectStorage(tempDir.toString())
        val content = "0123456789abcdef".toByteArray()

        val meta = storage.putObject(
            bucket = "waves-public",
            key = "public/goods/sample.txt",
            inputStream = ByteArrayInputStream(content),
            contentLength = content.size.toLong(),
            contentType = "text/plain",
        )
        assertThat(meta.contentLength).isEqualTo(16L)
        assertThat(meta.eTag).isNotBlank()

        val head = storage.headObject("waves-public", "public/goods/sample.txt")
        assertThat(head).isNotNull
        assertThat(head!!.contentLength).isEqualTo(16L)

        storage.getObject("waves-public", "public/goods/sample.txt").use { stream ->
            assertThat(stream.partial).isFalse()
            assertThat(stream.totalSize).isEqualTo(16L)
            assertThat(stream.inputStream.readAllBytes()).isEqualTo(content)
        }

        storage.getObject("waves-public", "public/goods/sample.txt", ByteRange(4, 9)).use { stream ->
            assertThat(stream.partial).isTrue()
            assertThat(stream.rangeStart).isEqualTo(4L)
            assertThat(stream.rangeEndInclusive).isEqualTo(9L)
            assertThat(stream.contentLength).isEqualTo(6L)
            assertThat(stream.totalSize).isEqualTo(16L)
            assertThat(String(stream.inputStream.readAllBytes())).isEqualTo("456789")
        }

        storage.getObject("waves-public", "public/goods/sample.txt", ByteRange(10, null)).use { stream ->
            assertThat(stream.partial).isTrue()
            assertThat(stream.contentLength).isEqualTo(6L)
            assertThat(String(stream.inputStream.readAllBytes())).isEqualTo("abcdef")
        }

        storage.deleteObject("waves-public", "public/goods/sample.txt")
        assertThat(storage.headObject("waves-public", "public/goods/sample.txt")).isNull()
        assertThatThrownBy {
            storage.getObject("waves-public", "public/goods/sample.txt")
        }.isInstanceOf(StorageObjectNotFoundException::class.java)
    }

    @Test
    fun `rejects path traversal and unsupported presign`() {
        val storage = LocalObjectStorage(tempDir.toString())

        assertThatThrownBy {
            storage.putObject(
                bucket = "waves-public",
                key = "../../escape.txt",
                inputStream = ByteArrayInputStream("x".toByteArray()),
                contentLength = 1,
                contentType = "text/plain",
            )
        }.isInstanceOf(StorageOperationException::class.java)

        assertThatThrownBy {
            storage.ensureBucket("../bad")
        }.isInstanceOf(StorageOperationException::class.java)

        assertThatThrownBy {
            storage.presignPut("waves-public", "a.png", "image/png", 60)
        }.isInstanceOf(UnsupportedOperationException::class.java)

        assertThatThrownBy {
            storage.presignGet("waves-public", "a.png", 60)
        }.isInstanceOf(UnsupportedOperationException::class.java)
    }
}
