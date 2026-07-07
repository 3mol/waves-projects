package cc.miaooo.waves.task.storage

import java.io.InputStream

/**
 * 文件存储端口。实现由 profile 切换：[LocalTaskStorage] / `S3TaskStorage`。
 *
 * 句约定：调用方先 [generateKey] 拿到存储 key，再 [upload]；
 * [upload] 返回的 URL 必须能直接喂回给 [download] / [delete] —— 这是契约的不变量，
 * 调用方不需要关心 URL 的具体形态。
 */
interface TaskStorage {

    /** 上传 InputStream 内容到指定 key，返回可访问 URL。 */
    fun upload(inputStream: InputStream, key: String): String

    /** 下载 URL 对应文件，返回 InputStream。URL 必须由 [upload] 返回。 */
    fun download(url: String): InputStream

    /** 删除 URL 对应文件。URL 必须由 [upload] 返回。删除不存在的文件不抛异常。 */
    fun delete(url: String)

    /** 生成存储 key：如 `TASK-20260707-0001-input.xlsx`。 */
    fun generateKey(taskCode: String, suffix: String): String =
        "${taskCode}-${suffix}.xlsx"
}
