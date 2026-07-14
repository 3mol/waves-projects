package cc.miaooo.waves.logistics.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.ChannelType
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "logistics_channel",
    uniqueConstraints = [UniqueConstraint(columnNames = ["code"])],
)
class LogisticsChannel : BaseEntity() {

    @Column(nullable = false)
    var code: String = ""

    @Column(nullable = false)
    var name: String = ""

    @Column(nullable = false)
    var carrier: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var type: ChannelType = ChannelType.INTERNATIONAL_EXPRESS

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "logistics_channel_supported_attribute",
        joinColumns = [JoinColumn(name = "channel_id")],
    )
    @Column(name = "attribute_code")
    @OrderBy
    var supportedLogisticsAttributes: MutableList<String> = mutableListOf()

    @Column(nullable = false)
    var enabled: Boolean = true
}
