package cc.miaooo.waves.gateway.ops

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import cc.miaooo.waves.gateway.security.GatewayAuthProperties
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.cloud.gateway.route.RouteDefinition
import org.springframework.cloud.gateway.route.RouteDefinitionLocator
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.time.Duration

@Service
class EventOpsCatalogService(
    private val routeDefinitionLocator: RouteDefinitionLocator,
    webClientBuilder: WebClient.Builder,
    private val authProperties: GatewayAuthProperties,
    private val opsProperties: GatewayOpsProperties,
    private val objectMapper: ObjectMapper,
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val webClient = webClientBuilder.build()

    internal data class OpsRouteTarget(
        val code: String,
        val baseUri: String,
    )

    fun fetchCatalog(): Mono<EventOpsCatalog> =
        discoverTargets().flatMap { targets ->
            if (targets.isEmpty()) {
                Mono.just(EventOpsCatalog(dltServices = emptyList(), outboxServices = emptyList()))
            } else {
                val internalToken = WavesAuthTokenCodec.sign(
                    AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-gateway"),
                    authProperties.internalSecret,
                    authProperties.contextTtlSeconds,
                )
                Flux.fromIterable(targets)
                    .flatMapSequential(
                        { target -> probeService(target, internalToken) },
                        MAX_CONCURRENCY,
                    )
                    .collectList()
                    .map { probed ->
                        val dltServices = probed
                            .filter { it.second.dltEnabled }
                            .map { (target, meta) ->
                                EventOpsServiceEntry(
                                    code = target.code,
                                    label = meta.label.trim().ifBlank { target.code },
                                    topics = meta.dltTopics.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                                )
                            }
                        val outboxServices = probed
                            .filter { it.second.outboxEnabled }
                            .map { (target, meta) ->
                                EventOpsServiceEntry(
                                    code = target.code,
                                    label = meta.label.trim().ifBlank { target.code },
                                    topics = meta.outboxTopics.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                                )
                            }
                        EventOpsCatalog(
                            dltServices = dltServices,
                            outboxServices = outboxServices,
                        )
                    }
            }
        }

    internal fun discoverTargets(): Mono<List<OpsRouteTarget>> =
        routeDefinitionLocator.routeDefinitions
            .flatMapIterable { route -> extractOpsTargets(route) }
            .collectList()
            .map { list -> list.distinctBy { it.code } }

    private fun extractOpsTargets(route: RouteDefinition): List<OpsRouteTarget> {
        val baseUri = route.uri?.toString()?.trimEnd('/') ?: return emptyList()
        if (baseUri.isBlank()) return emptyList()
        val targets = mutableListOf<OpsRouteTarget>()
        for (predicate in route.predicates) {
            if (!predicate.name.equals("Path", ignoreCase = true)) continue
            for (rawArg in predicate.args.values) {
                for (pattern in rawArg.split(',')) {
                    val match = OPS_ROUTE_REGEX.matchEntire(pattern.trim()) ?: continue
                    val segment = match.groupValues[1]
                    if (segment.equals(RESERVED_EVENTS_SEGMENT, ignoreCase = true)) continue
                    targets.add(OpsRouteTarget(code = segment, baseUri = baseUri))
                }
            }
        }
        return targets
    }

    private fun probeService(
        target: OpsRouteTarget,
        internalToken: String,
    ): Mono<Pair<OpsRouteTarget, DownstreamEventOpsMetadata>> {
        val url = "${target.baseUri}/api/ops/${target.code}/metadata"
        val timeout = Duration.ofMillis(opsProperties.probeTimeoutMs.coerceAtLeast(200L))
        return webClient.get()
            .uri(url)
            .header(AuthHeaders.HEADER_INTERNAL_TOKEN, internalToken)
            .exchangeToMono { resp ->
                when {
                    resp.statusCode() == HttpStatus.NOT_FOUND -> {
                        log.debug("跳过未启用运维元数据的服务: service={}, url={}", target.code, url)
                        resp.releaseBody().then(Mono.empty())
                    }
                    !resp.statusCode().is2xxSuccessful -> {
                        log.warn("探测运维元数据返回非 2xx: service={}, status={}", target.code, resp.statusCode())
                        resp.releaseBody().then(Mono.empty())
                    }
                    else -> resp.bodyToMono(String::class.java).flatMap { raw ->
                        val dto = objectMapper.readValue(
                            raw,
                            object : TypeReference<ResponseDto<DownstreamEventOpsMetadata>>() {},
                        )
                        val data = dto.data
                        if (dto.code != 200 || data == null) {
                            log.warn(
                                "探测运维元数据业务响应异常: service={}, code={}, message={}",
                                target.code, dto.code, dto.message,
                            )
                            Mono.empty()
                        } else {
                            if (data.code.isNotBlank() && data.code != target.code) {
                                log.warn(
                                    "下游运维元数据 code 与网关路由段不一致，已按路由段暴露: routeCode={}, reportedCode={}",
                                    target.code, data.code,
                                )
                            }
                            Mono.just(target to data)
                        }
                    }
                }
            }
            .timeout(timeout)
            .onErrorResume { err ->
                log.warn("探测下游运维元数据失败，已跳过: service={}, error={}", target.code, err.message)
                Mono.empty()
            }
    }

    companion object {
        private const val MAX_CONCURRENCY = 8
        private const val RESERVED_EVENTS_SEGMENT = "events"
        private val OPS_ROUTE_REGEX = Regex("^/api/ops/([^/*]+)/\\*\\*$")
    }
}
