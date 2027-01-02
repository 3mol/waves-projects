package cc.miaooo.waves.goods.sourcing.entity

enum class SourcingTriggerMode {
    OFFER_URLS,
}

enum class SourcingJobStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    PARTIAL_FAILED,
    FAILED,
}

enum class SourcingDraftStatus {
    DRAFT,
    IMPORTED,
    IGNORED,
}

enum class SpecMappingMode {
    AUTO_CREATE,
    MAP_EXISTING,
}
