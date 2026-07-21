package cc.miaooo.waves.common.dto

import org.springframework.data.domain.Page

data class PageResponse<T>(
    val content: List<T>,
    val total: Long,
    val page: Int,
    val size: Int
)

fun <T, R> Page<T>.toResponse(mapper: (T) -> R): PageResponse<R> =
    PageResponse(
        content = content.map(mapper),
        total = totalElements,
        page = number,
        size = size
    )
