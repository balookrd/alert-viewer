import java.time.LocalDate
import java.time.ZoneOffset

plugins {
    java
    id("org.springframework.boot") version "3.5.16"
    id("io.spring.dependency-management") version "1.1.7"
}

fun resolveCalVer(): String {
    val explicit = providers.gradleProperty("appVersion").orNull
    if (!explicit.isNullOrBlank()) {
        return explicit
    }
    val described = runCatching {
        val process = ProcessBuilder("git", "describe", "--tags", "--long", "--match", "v[0-9]*.[0-9]*.[0-9]*", "HEAD")
            .directory(projectDir)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        if (process.waitFor() == 0 && output.isNotEmpty()) output else null
    }.getOrNull()

    if (described != null) {
        val match = Regex("""^v(\d+\.\d+\.\d+)-(\d+)-g([0-9a-f]+)$""").matchEntire(described)
        if (match != null) {
            val (ver, dist, sha) = match.destructured
            val shortSha = sha.take(8)
            return if (dist == "0") ver else "$ver-$dist-$shortSha"
        }
    }

    val now = LocalDate.now(ZoneOffset.UTC)
    val baseCalVer = "${now.year % 100}.${now.monthValue}.0"
    val shortSha = runCatching {
        val process = ProcessBuilder("git", "rev-parse", "--short=8", "HEAD")
            .directory(projectDir)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        if (process.waitFor() == 0 && output.isNotEmpty()) output else null
    }.getOrNull()

    return if (shortSha != null) "$baseCalVer-$shortSha" else "$baseCalVer-dev"
}

group = "com.alertviewer"
version = resolveCalVer()

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

extra["testcontainers.version"] = "1.21.4"
extra["flyway.version"] = "13.14.0"
extra["postgresql.version"] = "42.7.15"

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
    useJUnitPlatform()
}
