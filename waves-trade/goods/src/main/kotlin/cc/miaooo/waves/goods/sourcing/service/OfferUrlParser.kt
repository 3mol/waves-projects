package cc.miaooo.waves.goods.sourcing.service

data class ParsedOfferInputs(
    val entries: List<ParsedOfferEntry>,
    val invalidInputs: List<String>,
)

data class ParsedOfferEntry(
    val offerId: String,
    val canonicalUrl: String,
)

/**
 * 1688 商品链接 / OfferID 清洗去重工具：
 * 支持 `detail.1688.com/offer/{id}.html`、`m.1688.com/offer/{id}.html`、带 query 参数链接及纯数字 ID。
 */
object OfferUrlParser {

    private val PURE_ID_REGEX = Regex("^\\d{6,20}$")
    private val OFFER_URL_REGEX = Regex(
        """https?://(?:detail|m|qr|work)\.1688\.com/offer/(\d{6,20})\.html(?:[?#].*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val FALLBACK_OFFER_PATH_REGEX = Regex(
        """1688\.com/offer/(\d{6,20})""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(rawInputs: List<String>): ParsedOfferInputs {
        val seen = LinkedHashMap<String, ParsedOfferEntry>()
        val invalids = mutableListOf<String>()

        for (raw in rawInputs) {
            for (token in raw.split('\n', '\r', ',', ';', '，', '；')) {
                val trimmed = token.trim()
                if (trimmed.isEmpty()) continue
                val offerId = extractOfferId(trimmed)
                if (offerId == null) {
                    invalids.add(trimmed)
                } else if (!seen.containsKey(offerId)) {
                    seen[offerId] = ParsedOfferEntry(
                        offerId = offerId,
                        canonicalUrl = canonicalUrl(offerId),
                    )
                }
            }
        }
        return ParsedOfferInputs(
            entries = seen.values.toList(),
            invalidInputs = invalids,
        )
    }

    fun extractOfferId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        if (PURE_ID_REGEX.matches(trimmed)) return trimmed
        OFFER_URL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        FALLBACK_OFFER_PATH_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    fun canonicalUrl(offerId: String): String = "https://detail.1688.com/offer/${offerId.trim()}.html"
}
