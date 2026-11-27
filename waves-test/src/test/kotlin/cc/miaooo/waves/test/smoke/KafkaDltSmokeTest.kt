package cc.miaooo.waves.test.smoke

import cc.miaooo.waves.test.common.SmokeConfig
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.AdminClientConfig
import org.apache.kafka.clients.admin.ListTopicsOptions
import org.apache.kafka.clients.admin.OffsetSpec
import org.apache.kafka.common.TopicPartition
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.Properties
import java.util.concurrent.TimeUnit

/**
 * Kafka DLT 死信净度冒烟校验（#62）：
 * 通过 Kafka [AdminClient] 检查全仓 `*.DLT` / `*-dlt` topic 无意外新增死信堆积。
 */
@Tag("db-smoke")
class KafkaDltSmokeTest {

    @Test
    fun `no Kafka DLT topics contain unexpected dead-letter messages`() {
        val props = Properties().apply {
            setProperty(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, SmokeConfig.KAFKA_BOOTSTRAP_SERVERS)
            setProperty(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, "10000")
            setProperty(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, "15000")
        }

        AdminClient.create(props).use { admin ->
            val nodes = admin.describeCluster().nodes().get(15, TimeUnit.SECONDS)
            assertThat(nodes).isNotEmpty()

            val topics = admin.listTopics(ListTopicsOptions().listInternal(false))
                .names()
                .get(15, TimeUnit.SECONDS)
            val dltTopics = topics.filter(SmokeConfig::isDltTopic).sorted()
            if (dltTopics.isEmpty()) {
                return
            }

            val descriptions = admin.describeTopics(dltTopics)
                .allTopicNames()
                .get(15, TimeUnit.SECONDS)

            val partitions = descriptions.entries.flatMap { (topic, desc) ->
                desc.partitions().map { TopicPartition(topic, it.partition()) }
            }
            if (partitions.isEmpty()) {
                return
            }

            val earliestOffsets = admin.listOffsets(partitions.associateWith { OffsetSpec.earliest() })
                .all()
                .get(15, TimeUnit.SECONDS)
            val latestOffsets = admin.listOffsets(partitions.associateWith { OffsetSpec.latest() })
                .all()
                .get(15, TimeUnit.SECONDS)

            val countsByTopic = dltTopics.associateWith { topic ->
                partitions
                    .filter { it.topic() == topic }
                    .sumOf { tp ->
                        val earliest = earliestOffsets[tp]?.offset() ?: 0L
                        val latest = latestOffsets[tp]?.offset() ?: 0L
                        (latest - earliest).coerceAtLeast(0L)
                    }
            }

            val nonEmpty = countsByTopic.filterValues { it > 0L }
            assertThat(nonEmpty)
                .overridingErrorMessage("Unexpected dead-letter messages in Kafka DLT topics: %s", nonEmpty)
                .isEmpty()
        }
    }
}
