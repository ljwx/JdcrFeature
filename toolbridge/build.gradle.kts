import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    `maven-publish`
}

group = providers.gradleProperty("group").getOrElse("com.jdcr")
version = providers.gradleProperty("version").getOrElse("1.0.0-SNAPSHOT")

kotlin {
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    jvmToolchain(17)
    android {
        namespace = "com.jdcr.toolbridge"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 24
        compilerOptions { jvmTarget = JvmTarget.JVM_11 }
        withHostTest {}
        optimization.consumerKeepRules.apply {
            publish = true
            file("consumer-rules.pro")
        }
    }
    val buildDemo = providers.gradleProperty("knDemo").isPresent
    val appleTargets = listOf(iosArm64(), iosSimulatorArm64())
    if (buildDemo) {
        appleTargets.forEach { target ->
            target.binaries.framework {
                baseName = "ToolBridgeDemo"
                isStatic = true
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api("com.github.jdcr:jdcrhybrid:1.0.0-SNAPSHOT")
            api("com.github.jdcr:hybrid-compose:1.0.0-SNAPSHOT")
            api(libs.coroutines.core)
            api(libs.serialization.json)
            api(libs.compose.runtime)
            api(libs.compose.ui)
            implementation(libs.compose.foundation)
            implementation(libs.jdcr.permissions)
            implementation(libs.jdcr.player)
            implementation(libs.jdcr.pcm)
            implementation(libs.jdcr.ble)
            implementation(libs.jdcr.camera)
        }
        if (buildDemo) {
            iosMain {
                kotlin.srcDir("../iosDemo/src")
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
        androidMain.dependencies {
            implementation(libs.androidx.webkit)
            api(libs.androidx.activity)
            implementation(libs.jdcr.bluetooth)
            implementation(libs.jdcr.recorder)
            implementation(libs.jdcr.camerabase)
            implementation(libs.coroutines.android)
        }
        named("androidHostTest") {
            dependencies { implementation(libs.junit) }
        }
    }
}

publishing.publications.withType<MavenPublication>().configureEach {
    if (name == "android") artifactId = "toolbridge"
    if (name.startsWith("ios")) {
        val metadata = "${name}MetadataElements"
        artifact(providers.provider { tasks.getByName(metadata).outputs.files.singleFile }) {
            extension = "jar"
            builtBy(providers.provider { tasks.getByName(metadata) })
        }
        pom.packaging = "klib"
    }
}
