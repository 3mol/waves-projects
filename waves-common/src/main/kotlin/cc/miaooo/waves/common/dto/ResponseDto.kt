package cc.miaooo.waves.common.dto

import cc.miaooo.waves.common.exception.BusinessException

data class ResponseDto<T>(
    val code: Int = 200,
    val message: String = "success",
    val data: T? = null
) {
    companion object {
        fun <T> success(data: T? = null) = ResponseDto(data = data)
        fun <T> success(message: String, data: T? = null) = ResponseDto(message = message, data = data)
        fun <T> error(code: Int = 500, message: String = "error") = ResponseDto<T>(code = code, message = message)
    }
}

/**
 * 解包 [ResponseDto] 并强制校验业务结果：`code != 200` 时抛出携带上游真实
 * code/message 的 [BusinessException]；`code == 200` 但 `data == null` 视为契约违约同样抛错。
 *
 * 服务间 Feign 调用必须统一走本函数解包。原因是 GlobalExceptionHandler 对
 * BusinessException 返回 HTTP 200 + `code != 200`，Feign 不会抛异常——若调用方直接取
 * `response.data` 并用 `?: emptyList()` 之类兜底，上游业务错误会被空数据吞掉，
 * 最终在本地误报成别的错误码（如把 goods 的 GOODS_UNAVAILABLE 误报成 GOODS_NOT_FOUND），
 * 误导排障。经本函数解包后异常保留上游错误码，消费端可按 code 精确分类
 * （如区分「SKU 不存在」与「调用 goods 瞬时失败」）。
 *
 * 注意：契约上明确允许空 data 的端点（如 `ResponseDto<Unit>` 的纯动作型接口）
 * 不应使用本函数，应自行检查 code。
 */
fun <T> ResponseDto<T>.unwrapOrThrow(): T {
    if (code != 200) {
        throw BusinessException(code, message)
    }
    return data ?: throw BusinessException(
        500,
        "上游响应 code=200 但 data 为 null（契约违约或上游空返回语义）: $message"
    )
}
