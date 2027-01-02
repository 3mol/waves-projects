{{/*
通用标签（不加 Release.Name 前缀到资源名，以对齐网关与 Feign 的固定域名 http://waves-<svc>:8080）
*/}}
{{- define "waves.labels" -}}
helm.sh/chart: {{ printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" | quote }}
app.kubernetes.io/part-of: waves
app.kubernetes.io/managed-by: {{ .Release.Service | quote }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end -}}

{{/*
组件级标签（用于 Deployment / Service / ConfigMap / PVC 等外层资源 metadata）
*/}}
{{- define "waves.componentLabels" -}}
app.kubernetes.io/name: {{ .name | quote }}
app.kubernetes.io/instance: {{ .root.Release.Name | quote }}
app.kubernetes.io/component: {{ .component | quote }}
{{ include "waves.labels" .root }}
{{- end -}}

{{/*
PodTemplate 专用标签（省略 helm.sh/chart，并将 app.kubernetes.io/version 绑定到该服务自身解析出的 image tag）。
用于差异化发布时确保未改动服务在 Chart 版本递增后 PodTemplate 零变化、不触发无关滚动重启。
*/}}
{{- define "waves.podLabels" -}}
{{- $ver := .imageTag | default .root.Values.global.image.tag | default .root.Chart.AppVersion -}}
app.kubernetes.io/name: {{ .name | quote }}
app.kubernetes.io/instance: {{ .root.Release.Name | quote }}
app.kubernetes.io/component: {{ .component | quote }}
app.kubernetes.io/part-of: waves
app.kubernetes.io/managed-by: {{ .root.Release.Service | quote }}
app.kubernetes.io/version: {{ $ver | quote }}
{{- end -}}

{{/*
从完整镜像地址提取稳定的镜像标签（用于基础组件 PodTemplate 的 app.kubernetes.io/version）。
处理 registry:port/repo:tag、repo:tag@sha256:...、仅 digest 或无显式 tag 等形态；始终返回非空合法标签值，
避免回退到 Chart.AppVersion 导致基础组件随 Chart 版本递增发生无关滚动重启。
*/}}
{{- define "waves.imageTagFromRef" -}}
{{- $noDigest := (splitList "@" (toString .)) | first -}}
{{- $lastSeg := (splitList "/" $noDigest) | last -}}
{{- $tag := "latest" -}}
{{- if contains ":" $lastSeg -}}
  {{- $parsed := (splitList ":" $lastSeg) | last | trim -}}
  {{- if $parsed -}}
    {{- $tag = $parsed -}}
  {{- end -}}
{{- end -}}
{{- $tag | trunc 63 | trimSuffix "-" | trimSuffix "_" | trimSuffix "." -}}
{{- end -}}

{{/*
组件选择器标签
*/}}
{{- define "waves.selectorLabels" -}}
app.kubernetes.io/name: {{ .name | quote }}
app.kubernetes.io/instance: {{ .root.Release.Name | quote }}
{{- end -}}

{{/*
共享 ConfigMap 数据内容（同时用于渲染与 PodTemplate checksum，避免 Chart 版本变动引发无关重启）
*/}}
{{- define "waves.commonConfigData" -}}
TZ: {{ .Values.global.timezone | quote }}
LOGGING_STRUCTURED_FORMAT_CONSOLE: {{ .Values.global.logging.structuredFormat | quote }}
SERVER_SHUTDOWN: {{ .Values.global.shutdown.mode | quote }}
SPRING_LIFECYCLE_TIMEOUT_PER_SHUTDOWN_PHASE: {{ .Values.global.shutdown.timeoutPerPhase | quote }}
MANAGEMENT_OTLP_TRACING_EXPORT_ENABLED: {{ .Values.observability.otlp.enabled | quote }}
MANAGEMENT_OTLP_TRACING_ENDPOINT: {{ .Values.observability.otlp.endpoint | quote }}
SPRING_KAFKA_BOOTSTRAP_SERVERS: {{ include "waves.kafkaBootstrapServers" . | quote }}
SPRING_DATA_REDIS_HOST: {{ include "waves.redisHost" . | quote }}
SPRING_DATA_REDIS_PORT: {{ include "waves.redisPort" . | quote }}
WAVES_AUTH_COOKIE_SECURE: {{ .Values.auth.cookieSecure | quote }}
{{- end -}}

{{/*
Secret stringData 内容（同时用于渲染与 PodTemplate checksum，避免 Chart 版本变动引发无关重启）
*/}}
{{- define "waves.secretData" -}}
WAVES_AUTH_INTERNAL_SECRET: {{ .Values.secrets.authInternalSecret | quote }}
WAVES_AUTH_BOOTSTRAP_ADMIN_PASSWORD: {{ .Values.secrets.bootstrapPasswords.admin | quote }}
WAVES_AUTH_BOOTSTRAP_OPERATOR_PASSWORD: {{ .Values.secrets.bootstrapPasswords.operator | quote }}
WAVES_AUTH_BOOTSTRAP_VIEWER_PASSWORD: {{ .Values.secrets.bootstrapPasswords.viewer | quote }}
POSTGRES_ADMIN_PASSWORD: {{ .Values.secrets.postgresqlAdminPassword | quote }}
{{- if include "waves.redisAuthEnabled" . }}
REDIS_PASSWORD: {{ .Values.secrets.redisPassword | quote }}
{{- end }}
{{- if eq .Values.storage.provider "s3" }}
WAVES_STORAGE_S3_ACCESS_KEY: {{ .Values.secrets.s3AccessKey | quote }}
WAVES_STORAGE_S3_SECRET_KEY: {{ .Values.secrets.s3SecretKey | quote }}
{{- end }}
{{- range $svc, $pwd := .Values.secrets.dbPasswords }}
{{ include "waves.dbPasswordKey" $svc }}: {{ $pwd | quote }}
{{- end }}
{{- end -}}

{{/*
镜像地址拼装：tag 留空依次回退 global.image.tag 与 Chart.AppVersion
*/}}
{{- define "waves.image" -}}
{{- $tag := .tag | default .root.Values.global.image.tag | default .root.Chart.AppVersion -}}
{{- printf "%s/%s/%s:%s" .root.Values.global.image.registry .root.Values.global.image.owner .repository $tag -}}
{{- end -}}

{{/*
Secret 名称（支持 existingSecret 复用外部 Secret）
*/}}
{{- define "waves.secretName" -}}
{{- .Values.secrets.existingSecret | default "waves-secrets" -}}
{{- end -}}

{{/*
服务名转 Secret key：waves-supply-chain -> DB_PASS_WAVES_SUPPLY_CHAIN
*/}}
{{- define "waves.dbPasswordKey" -}}
{{- printf "DB_PASS_%s" (. | upper | replace "-" "_") -}}
{{- end -}}

{{/*
StorageClassName（组件级覆盖 -> 全局 -> 集群默认）
*/}}
{{- define "waves.storageClass" -}}
{{- .storageClassName | default .root.Values.global.storageClassName | default "" -}}
{{- end -}}

{{/*
PostgreSQL 连接参数
*/}}
{{- define "waves.pgHost" -}}
{{- if .Values.infra.postgresql.enabled -}}waves-postgres{{- else -}}{{ required "external.postgresql.host is required when infra.postgresql.enabled=false" .Values.external.postgresql.host }}{{- end -}}
{{- end -}}

{{- define "waves.pgPort" -}}
{{- if .Values.infra.postgresql.enabled -}}5432{{- else -}}{{ .Values.external.postgresql.port | default 5432 }}{{- end -}}
{{- end -}}

{{- define "waves.pgJdbcUrl" -}}
{{- $host := include "waves.pgHost" .root -}}
{{- $port := include "waves.pgPort" .root -}}
{{- $params := "" -}}
{{- if and (not .root.Values.infra.postgresql.enabled) .root.Values.external.postgresql.params -}}
{{- $params = printf "?%s" (trimPrefix "?" .root.Values.external.postgresql.params) -}}
{{- end -}}
{{- printf "jdbc:postgresql://%s:%s/%s%s" $host $port .dbName $params -}}
{{- end -}}

{{/*
Redis 连接参数
*/}}
{{- define "waves.redisHost" -}}
{{- if .Values.infra.redis.enabled -}}waves-redis{{- else -}}{{ required "external.redis.host is required when infra.redis.enabled=false" .Values.external.redis.host }}{{- end -}}
{{- end -}}

{{- define "waves.redisPort" -}}
{{- if .Values.infra.redis.enabled -}}6379{{- else -}}{{ .Values.external.redis.port | default 6379 }}{{- end -}}
{{- end -}}

{{- define "waves.redisAuthEnabled" -}}
{{- if .Values.infra.redis.enabled -}}
{{- if .Values.infra.redis.auth.enabled -}}true{{- end -}}
{{- else -}}
{{- if .Values.external.redis.authEnabled -}}true{{- end -}}
{{- end -}}
{{- end -}}

{{/*
Kafka Bootstrap Servers
*/}}
{{- define "waves.kafkaBootstrapServers" -}}
{{- if .Values.infra.kafka.enabled -}}waves-kafka:9092{{- else -}}{{ required "external.kafka.bootstrapServers is required when infra.kafka.enabled=false" .Values.external.kafka.bootstrapServers }}{{- end -}}
{{- end -}}

{{/*
initContainer 等待依赖的 shell 片段
*/}}
{{- define "waves.waitCommand" -}}
{{- $root := .root -}}
{{- $targets := .targets -}}
{{- $lines := list "set -e" -}}
{{- range $t := $targets -}}
  {{- if eq $t "postgresql" -}}
    {{- $host := include "waves.pgHost" $root -}}
    {{- $port := include "waves.pgPort" $root -}}
    {{- $lines = append $lines (printf "echo 'Waiting for postgresql %s:%s...'; until nc -z -w 2 %s %s; do sleep 2; done" $host $port $host $port) -}}
  {{- else if eq $t "redis" -}}
    {{- $host := include "waves.redisHost" $root -}}
    {{- $port := include "waves.redisPort" $root -}}
    {{- $lines = append $lines (printf "echo 'Waiting for redis %s:%s...'; until nc -z -w 2 %s %s; do sleep 2; done" $host $port $host $port) -}}
  {{- else if eq $t "kafka" -}}
    {{- $brokers := include "waves.kafkaBootstrapServers" $root -}}
    {{- $first := (splitList "," $brokers) | first | trim -}}
    {{- $parts := splitList ":" $first -}}
    {{- $host := index $parts 0 -}}
    {{- $port := "9092" -}}
    {{- if gt (len $parts) 1 -}}
      {{- $port = index $parts 1 -}}
    {{- end -}}
    {{- $lines = append $lines (printf "echo 'Waiting for kafka %s:%s...'; until nc -z -w 2 %s %s; do sleep 2; done" $host $port $host $port) -}}
  {{- else -}}
    {{- $lines = append $lines (printf "echo 'Waiting for %s http://%s:8080/actuator/health...'; until wget -q -T 2 -O /dev/null http://%s:8080/actuator/health; do sleep 2; done" $t $t $t) -}}
  {{- end -}}
{{- end -}}
{{- join "\n" $lines -}}
{{- end -}}
