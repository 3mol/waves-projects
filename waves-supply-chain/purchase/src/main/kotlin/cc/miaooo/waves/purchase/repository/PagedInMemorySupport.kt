package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.entity.BaseEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable

/** 内存仓储分页切片的共用实现：与 JPA 分页同样返回总数与页码信息。 */
internal object PagedInMemorySupport {

    /** 对已排好序的全量集合按 [pageable] 切片；越界页返回空内容但保留总数。 */
    fun <T : BaseEntity> pageOf(sorted: List<T>, pageable: Pageable): Page<T> {
        // offset 为 Long：超大页码先夹到集合范围内再转 Int，避免直接 toInt 溢出成负数下标
        val from = pageable.offset.coerceIn(0L, sorted.size.toLong()).toInt()
        val to = (from + pageable.pageSize).coerceAtMost(sorted.size)
        val content = if (from >= to) emptyList() else sorted.subList(from, to)
        return PageImpl(content, pageable, sorted.size.toLong())
    }
}
