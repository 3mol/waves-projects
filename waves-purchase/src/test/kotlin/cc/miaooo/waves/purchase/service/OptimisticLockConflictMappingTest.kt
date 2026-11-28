package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.exception.OptimisticLockExceptionHandler
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.orm.ObjectOptimisticLockingFailureException

/**
 * #74 并发冲突错误码映射单测：db profile 下 @Version 乐观锁冲突
 * 必须映射为可重试业务码 9001（HTTP 200 + CONCURRENT_CONFLICT），
 * 而不是裸 500——采购单据并发编辑场景的客户端重试依据。
 */
@Tag("purchase")
class OptimisticLockConflictMappingTest {

    private val handler = OptimisticLockExceptionHandler()

    @Test
    @DisplayName("handleOptimisticLockingFailure：乐观锁冲突映射为业务码 9001（可重试）")
    fun shouldMapOptimisticLockFailureToConcurrentConflictCode() {
        val ex = ObjectOptimisticLockingFailureException(
            PurchaseOrderStaleState::class.java,
            1L,
        )

        val response = handler.handleOptimisticLockingFailure(ex)

        assertThat(response.code).isEqualTo(BusinessException.CONCURRENT_CONFLICT)
        assertThat(response.code).isEqualTo(9001)
        assertThat(response.message).startsWith("并发冲突")
    }

    /** 仅用于构造异常的实体类标记（避免直接依赖 JPA 实体触发不必要的加载语义） */
    private class PurchaseOrderStaleState
}
