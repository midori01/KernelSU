plugins {
    alias(libs.plugins.agp.app) apply false
    alias(libs.plugins.kotlin) apply false
    alias(libs.plugins.compose.compiler) apply false
}

extra["androidMinSdkVersion"] = 29
extra["androidTargetSdkVersion"] = 37
extra["androidCompileSdkVersion"] = 37
extra["androidCompileSdkVersionMinor"] = 2
extra["androidBuildToolsVersion"] = "37.0.0"
extra["androidCompileNdkVersion"] = libs.versions.ndk.get()
extra["androidSourceCompatibility"] = JavaVersion.VERSION_21
extra["androidTargetCompatibility"] = JavaVersion.VERSION_21
extra["managerVersionCode"] = getVersionCode()
extra["managerVersionName"] = getVersionName()

fun getGitCommitCount(): Int {
    return try {
        val process = Runtime.getRuntime().exec(arrayOf("git", "rev-list", "--count", "HEAD"))
        process.inputStream.bufferedReader().use { it.readText().trim().toIntOrNull() ?: 0 }
    } catch (_: Exception) {
        0
    }
}

fun getGitDescribe(): String {
    return try {
        val process = Runtime.getRuntime().exec(arrayOf("git", "describe", "--tags", "--always"))
        process.inputStream.bufferedReader().use { it.readText().trim().ifEmpty { "unknown" } }
    } catch (_: Exception) {
        "unknown"
    }
}

fun getVersionCode(): Int {
    val commitCount = getGitCommitCount()
    return 30999 + commitCount
}

fun getVersionName(): String {
    val envVersion = System.getenv("KSU_VERSION_NAME")
    if (envVersion != null) return envVersion

    if (project.hasProperty("VERSION_NAME")) {
        return project.property("VERSION_NAME").toString()
    }

    return getGitDescribe()
}
