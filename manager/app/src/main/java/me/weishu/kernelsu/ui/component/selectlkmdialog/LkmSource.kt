package me.weishu.kernelsu.ui.component.selectlkmdialog

import me.weishu.kernelsu.BuildConfig
import me.weishu.kernelsu.ui.screen.install.LkmVariant
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val lkmDateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm xx", Locale.ROOT)

internal data class LkmSource(val sha: String, val time: Long, val offset: ZoneOffset) {
    val shortSha get() = sha.take(7)
    val url get() = "https://github.com/${BuildConfig.LKM_REPO}/commit/$sha"
    val date get() = Instant.ofEpochSecond(time).atOffset(offset).format(lkmDateFormat)
}

internal val lkmSources by lazy {
    val entryPattern = Regex("""(\w+)=([0-9a-fA-F]{40}),([0-9]{1,11}),([+-][0-9]{4})""")
    BuildConfig.LKM_SOURCES.split(' ').mapNotNull { entry ->
        val (key, sha, time, zone) = entryPattern.matchEntire(entry)?.destructured ?: return@mapNotNull null
        val variant = when (key) {
            "kow" -> LkmVariant.KOWSU
            "xx" -> LkmVariant.XXKSU
            "next" -> LkmVariant.NEXTKSU
            "official" -> LkmVariant.OFFICIAL
            "resuki" -> LkmVariant.BAKASU
            else -> return@mapNotNull null
        }
        val offset = runCatching { ZoneOffset.of(zone) }.getOrNull() ?: return@mapNotNull null
        variant to LkmSource(sha, time.toLong(), offset)
    }.toMap()
}
