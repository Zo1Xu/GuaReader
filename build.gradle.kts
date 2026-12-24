import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType

plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.11.0"
}

group = "com.zzo1.guareader"
version = "0.4.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    // WOFF2 decoding for native Swing and Inlay rendering (AGPL-3.0).
    implementation("com.itextpdf:io:9.8.0") {
        exclude(group = "org.slf4j", module = "slf4j-api")
        exclude(group = "com.fasterxml.jackson.core")
        exclude(group = "com.fasterxml.jackson")
    }
    implementation("org.jsoup:jsoup:1.21.2")
    intellijPlatform {
        intellijIdeaCommunity("2024.3")
        testFramework(TestFrameworkType.Platform)
    }

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    // IntelliJ's JUnit 5 launcher listener still extends JUnit 4 TestCase.
    testImplementation("junit:junit:4.13.2")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "243"
        }
    }
    pluginVerification {
        ides {
            create(IntelliJPlatformType.IntellijIdeaCommunity, "2024.3")
            create(IntelliJPlatformType.IntellijIdeaCommunity, "2025.2.6.2")
        }
    }
}

tasks {
    processResources {
        from("LICENSE") { into("META-INF/licenses") }
        from("THIRD_PARTY_NOTICES.md") { into("META-INF") }
    }
    withType<JavaCompile>().configureEach {
        options.release = 21
        options.encoding = "UTF-8"
    }

    test {
        useJUnitPlatform()
    }
}
