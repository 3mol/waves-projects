package cc.miaooo.waves.demo.engine

import cc.miaooo.waves.demo.config.ThinkTimeConfig
import cc.miaooo.waves.demo.config.ThinkTimeDistribution
import org.springframework.stereotype.Component
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToLong

/**
 * 人工思考/操作耗时采样器：支持 FIXED / UNIFORM / LOGNORMAL，并统一乘以 global.timeScale。
 */
@Component
class ThinkTimeSampler {

    fun sampleMs(
        config: ThinkTimeConfig,
        timeScale: Double,
        nextUniform: () -> Double = { ThreadLocalRandom.current().nextDouble() },
        nextGaussian: () -> Double = { ThreadLocalRandom.current().nextGaussian() },
    ): Long {
        val base = when (config.distribution) {
            ThinkTimeDistribution.FIXED -> config.p50Ms.toDouble()
            ThinkTimeDistribution.UNIFORM -> {
                val low = config.p50Ms.toDouble()
                val high = config.p95Ms.toDouble().coerceAtLeast(low)
                low + (high - low) * nextUniform().coerceIn(0.0, 1.0)
            }
            ThinkTimeDistribution.LOGNORMAL -> {
                val p50 = config.p50Ms.coerceAtLeast(1L).toDouble()
                val p95 = config.p95Ms.toDouble().coerceAtLeast(p50)
                if (p95 <= p50) {
                    p50
                } else {
                    val mu = ln(p50)
                    // 标准正态 95 分位约 1.64485
                    val sigma = (ln(p95) - mu) / 1.64485
                    val raw = exp(mu + sigma * nextGaussian())
                    raw.coerceAtMost(p95 * 4.0)
                }
            }
        }
        val scaled = base * timeScale.coerceAtLeast(0.0)
        return scaled.roundToLong().coerceAtLeast(0L)
    }
}
