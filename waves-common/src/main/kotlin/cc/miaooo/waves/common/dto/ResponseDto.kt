package cc.miaooo.waves.common.dto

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
