plugins {
    `java-library`
    // id("com.github.spotbugs") version "6.0.25" // Disabled due to slow configuration
    // id("net.ltgt.errorprone") version "4.1.0" // Disabled due to configuration issues
}

dependencies {
    // Internal dependencies (proprietary)
    implementation(project(":community-core-engine"))
    implementation(project(":premium-core-engine"))
    implementation(project(":community-mcp-server"))
    implementation(project(":premium-experiment-engine"))
    implementation("com.fasterxml.jackson.core:jackson-databind:2.15.2")
    
    // External dependencies (must be Apache 2.0 compatible)
    implementation("org.slf4j:slf4j-api:2.0.9")
    
    // Spring dependencies
    implementation("org.springframework:spring-context:6.1.4")
    
    // MCP dependencies
    implementation("org.springaicommunity:mcp-annotations:0.8.0")
    
    // Lombok for annotations
    compileOnly("org.projectlombok:lombok:1.18.30")
    annotationProcessor("org.projectlombok:lombok:1.18.30")
    
    // Test dependencies
    testImplementation(platform("org.junit:junit-bom:5.10.1"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core:3.24.2")
    testImplementation("org.mockito:mockito-core:5.7.0")
    testImplementation("org.mockito:mockito-junit-jupiter:5.7.0")
}

// NOTE: This module is PROPRIETARY and not covered by Apache License 2.0
// Only included when building with -PpremiumEnabled=true

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        showStandardStreams = true
    }
    // Enable parallel test execution
    maxParallelForks = 4
}

// Fast test task for quick agent feedback
tasks.register<Test>("fastTest") {
    group = "verification"
    description = "Run fast unit tests only (excludes integration and slow tests)"

    useJUnitPlatform {
        excludeTags("slow")
    }
    testLogging {
        showStandardStreams = true
    }
    maxParallelForks = 4
}
