package cc.miaooo.waves.task.storage

import java.io.ByteArrayInputStream
import java.io.InputStream

/** 测试共用的内存 storage：upload 把 byte 数组存起来，download 取出对应 key 的 stream。 */
class FakeTaskStorage : TaskStorage {
    private val files = mutableMapOf<String, ByteArray>()

    override fun upload(inputStream: InputStream, key: String): String {
        files[key] = inputStream.readBytes()
        return "fake:///$key"
    }

    override fun download(url: String): InputStream {
        val key = url.substringAfterLast('/')
        return ByteArrayInputStream(files[key] ?: error("no file: $key"))
    }

    override fun delete(url: String) {
        files.remove(url.substringAfterLast('/'))
    }
}
