package cc.miaooo.waves.goods

import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * 验证 goods 删除本地 GlobalExceptionHandler 后，waves-common 的统一异常处理器
 * 经 auto-configuration 自动注册生效：@Valid 校验失败与业务异常都返回 ResponseDto 结构。
 *
 * in-memory profile 的 DataSource/JPA 排除与事务管理器由主配置提供
 * （application-in-memory.properties + InMemoryTransactionConfig）。
 */
@SpringBootTest(properties = [
    "spring.autoconfigure.exclude=" +
        "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration," +
        "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration," +
        "org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration",
    "waves.auth.permission-report.enabled=false",
])
@AutoConfigureMockMvc
class GlobalExceptionHandlerWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    fun `valid failure returns ResponseDto structure instead of spring default error json`() {
        mockMvc.perform(
            post("/api/category")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"code": "", "name": ""}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value(containsString("code: 分类编码不能为空")))
            .andExpect(jsonPath("$.message").value(containsString("name: 分类名称不能为空")))
    }

    @Test
    fun `business exception returns ResponseDto with business code`() {
        mockMvc.perform(get("/api/category/999999"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(1016))
            .andExpect(jsonPath("$.message").value(containsString("分类不存在")))
    }
}
