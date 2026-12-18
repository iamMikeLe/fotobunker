import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.openapi.generator)
}

// The API client is generated from the committed spec into build/ and never committed.
val generatedClientDirectory = layout.buildDirectory.dir("generated/openapi")

openApiGenerate {
    generatorName.set("kotlin")
    library.set("jvm-retrofit2")
    inputSpec.set(rootDir.resolve("../openapi/api.yaml").canonicalPath)
    outputDir.set(generatedClientDirectory)
    packageName.set("app.fotobunker.api.generated")
    apiPackage.set("app.fotobunker.api.generated.api")
    modelPackage.set("app.fotobunker.api.generated.model")
    validateSpec.set(true)
    cleanupOutput.set(true)
    generateApiDocumentation.set(false)
    generateModelDocumentation.set(false)
    generateApiTests.set(false)
    generateModelTests.set(false)
    configOptions.set(
        mapOf(
            "serializationLibrary" to "kotlinx_serialization",
            "useCoroutines" to "true",
            "omitGradleWrapper" to "true",
            "sourceFolder" to ".",
            "enumPropertyNaming" to "UPPERCASE",
        ),
    )
    globalProperties.set(mapOf("apis" to "", "models" to "", "supportingFiles" to "CollectionFormats.kt"))
}

// The version comes from the git tag: `-PappVersion=v1.2.3` (what the release workflow passes) or else
// `git describe`. Without a tag the build is 0.0.0-dev, code 1.
val appVersion: AppVersion =
    (
        providers.gradleProperty("appVersion").orNull
            ?: providers
                .exec {
                    commandLine("git", "describe", "--tags", "--match", "v[0-9]*")
                    isIgnoreExitValue = true
                }.standardOutput.asText
                .get()
    ).let { AppVersion.fromTag(it) } ?: AppVersion("0.0.0-dev", 1)

android {
    namespace = "app.fotobunker"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 2
            }
    }

    defaultConfig {
        applicationId = "app.fotobunker"
        minSdk = 29
        targetSdk = 37
        versionCode = appVersion.code
        versionName = appVersion.name
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The release workflow passes the keystore through environment variables. Without them (local builds)
    // the release build stays unsigned; the keystore itself is never committed.
    val releaseKeystorePath = providers.environmentVariable("ANDROID_KEYSTORE_FILE").orNull
    signingConfigs {
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        getByName("main").java.srcDir("src/main/kotlin")
        getByName("test").java.srcDir("src/test/kotlin")
        getByName("androidTest").java.srcDir("src/androidTest/kotlin")
        // The exported schemas, so the migration test can open an old database.
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
        // The shared sample set (Git LFS) is read by the on-device tests.
        getByName("androidTest").assets.srcDir(rootDir.resolve("../samples"))
    }

    testOptions {
        // Robolectric supplies android.net.Uri and friends to the tests that drive Media3 classes.
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.systemProperty("themeCss", rootDir.resolve("../docs/design/theme.css").canonicalPath) }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }
}

// Room writes each schema version here; the files are committed so migrations can be tested.
room {
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.kotlin?.addGeneratedSourceDirectory(
            tasks.openApiGenerate,
            org.openapitools.generator.gradle.plugin.tasks.GenerateTask::outputDir,
        )
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.hilt.compiler)
    // Hilt 2.61 reads Kotlin metadata up to 2.4; Kotlin is 2.5, so the processors need the newer reader.
    ksp(libs.kotlin.metadata.jvm)
    annotationProcessor(libs.kotlin.metadata.jvm)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.paging.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.testing)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.room.testing)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// The app must not depend on Google Play Services or Firebase (docs/decisions.md). Checks the resolved
// release runtime classpath, so a transitive dependency is caught too.
val checkNoPlayServices by tasks.registering {
    group = "verification"
    description = "Fails when the release runtime classpath contains Google Play Services, Play Core, Firebase or ML Kit."
    val root =
        configurations
            .named("releaseRuntimeClasspath")
            .flatMap { it.incoming.resolutionResult.rootComponent }
    doLast {
        val forbidden = listOf("com.google.android.gms", "com.google.android.play", "com.google.firebase", "com.google.mlkit")
        val modules = mutableSetOf<String>()

        fun visit(component: ResolvedComponentResult) {
            val module = component.moduleVersion ?: return
            if (!modules.add("${module.group}:${module.name}:${module.version}")) return
            component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { visit(it.selected) }
        }
        visit(root.get())
        val offending =
            modules.filter { module ->
                val group = module.substringBefore(":")
                forbidden.any { group == it || group.startsWith("$it.") }
            }
        check(offending.isEmpty()) { "Google Play Services or Firebase on the release classpath: $offending" }
    }
}

tasks.named("check") { dependsOn(checkNoPlayServices) }
