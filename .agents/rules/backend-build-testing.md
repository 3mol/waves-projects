---
trigger: model_decision
description: 构建或启动后端 Gradle 服务、调整 client 契约依赖、运行单元测试/E2E 集成测试或排查 CI 差异测试时参考。
---

# 后端构建、启动与测试规则

## 1. JDK 与 Gradle 9.6.1 构建

- **JDK 25 必须**：运行 `./gradlew` 前确认 `JAVA_HOME` 指向 JDK 25（例如 `export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal`）。字节码目标通过 `options.release.set(21)` 与 `JvmTarget.JVM_21` 保持 21，**禁止**设置 `java.toolchain.languageVersion = 21`。
- **单根多模块（29 个子项目）**：所有模块在 `settings.gradle.kts` 统一聚合，通过 `project(":...")` 直连，不再需要预装 `~/.m2` 或维护 Maven `pom.xml`。
- **Native 按需门控**：根 `build.gradle.kts` 仅在传入 `-Pnative` 或调用 `nativeCompile`/`processAot` 时为 5 个 Native 服务（`waves-auth`、`waves-base`、`waves-trade`、`waves-supply-chain`、`waves-stats`）挂载 `org.graalvm.buildtools.native`，保证日常 `bootJar` 与单测不触发 AOT。
- **常用命令**：
  ```bash
  ./gradlew test jacocoTestReport :waves-test:testClasses
  python3 .github/scripts/jacoco-summary.py
  ./gradlew :waves-trade:bootJar :waves-supply-chain:bootJar
  ./gradlew :waves-trade:nativeCompile -Pnative -PnativeAotProfiles=db
  ```
- **不要开启 `-Xjsr305=strict`**：否则 Spring Kafka `ConsumerProperties.groupId` 会被 Kotlin 误推导为只读 `val`。

## 2. 本地启动顺序（默认 `in-memory`）

按依赖顺序启动（支持直接 `./gradlew :<module>:bootRun`）：

1. `waves-auth`（8092）、`waves-base`（8084）
2. `waves-trade`（8094，聚合 `goods + order`）
3. `waves-supply-chain`（8095，聚合 `inventory + purchase + transfer + logistics + settlement`）
4. `waves-connector`（8090，`:waves-connector:sync-app:bootRun`，需 Kafka）
5. `waves-stats`（8089，需 Kafka + Redis）
6. `waves-gateway`（8080，统一入口）、`waves-task`（8091，按需）、`waves-demo`（8093，按需）

## 3. 测试与 E2E 命令

- **全仓单测（默认排除 `integration`、`db-smoke`）**：`./gradlew test jacocoTestReport`
- **E2E 与 `db-smoke`（`waves-test`）**：
  ```bash
  ./gradlew :waves-test:test -PtestTags=smoke
  ./gradlew :waves-test:test -PtestTags=db-smoke -Dsmoke.phase=seed -Dsmoke.seed.code=local-1
  ./gradlew :waves-test:test -PtestTags=db-smoke -Dsmoke.phase=verify -Dsmoke.seed.code=local-1
  ./gradlew :waves-test:test -PtestTags=integration -Duse.gateway=true
  ```
  `waves-test/build.gradle.kts` 会透传 `use.gateway`、`gateway.url`、`smoke.*`、`pg.*`、`kafka.*`、`*.url` 系统属性到测试 JVM。

## 4. CI 差异测试与差异化发布

- `.github/workflows/ci.yml` 通过 `.github/scripts/affected-modules.py` 解析 `project(":...")` 依赖图，仅构建和测试受影响 Gradle 模块并执行 `jacoco-summary.py` 门禁。
- `.github/workflows/release-images.yml` 按 tag 差异仅重建受影响镜像（`release_native` / `release_jvm` / `release_frontend`），再通过 `.github/scripts/merge-helm-image-tags.py` 合并上一版 OCI Chart 基线并按服务锁定 `image.tag`；`force_rebuild_all=true` 或基线缺失时自动回退全量重建。
