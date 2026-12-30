import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystorePath = System.getenv("KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val keystoreFile = keystorePath?.let { file(it) }?.takeIf { it.exists() }

android {
    namespace = "local.y700.livetheme"
    compileSdk = 36

    defaultConfig {
        applicationId = "local.y700.livetheme"
        minSdk = 34
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    androidResources {
        // Keep underscore-prefixed asset directories (e.g. packs/_profiles, packs/_template).
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~"
    }

    signingConfigs {
        if (keystoreFile != null) {
            create("release") {
                storeFile = keystoreFile
                storePassword = System.getenv("KEYSTORE_PASS") ?: ""
                keyAlias = System.getenv("KEY_ALIAS") ?: ""
                keyPassword = System.getenv("KEY_PASS") ?: ""
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keystoreFile != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
        disable += setOf("OldTargetApi", "GradleDependency", "NewerVersionAvailable")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

val syncShaders by tasks.registering(Sync::class) {
    from(rootProject.projectDir.resolve("../shaders")) {
        exclude("**/.git/**", "**/__pycache__/**", "**/*.pyc")
    }
    into(projectDir.resolve("src/main/assets/shaders"))
}

val syncPacks by tasks.registering(Sync::class) {
    from(rootProject.projectDir.resolve("../packs")) {
        exclude("**/.git/**", "**/__pycache__/**", "**/*.pyc")
    }
    into(projectDir.resolve("src/main/assets/packs"))
}

val syncSharedAssets by tasks.registering {
    dependsOn(syncShaders, syncPacks)
}

tasks.named("preBuild") {
    dependsOn(syncSharedAssets)
}

tasks.configureEach {
    if (
        (name.endsWith("Assets") && name != "syncSharedAssets") ||
        name.contains("Lint", ignoreCase = true)
    ) {
        dependsOn(syncSharedAssets)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
