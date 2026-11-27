package me.weishu.kernelsu.ui.viewmodel

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.system.Os
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.weishu.kernelsu.BuildConfig
import me.weishu.kernelsu.Natives
import me.weishu.kernelsu.data.repository.SettingsRepository
import me.weishu.kernelsu.data.repository.SettingsRepositoryImpl
import me.weishu.kernelsu.R
import me.weishu.kernelsu.getKernelVersion
import me.weishu.kernelsu.ksuApp
import me.weishu.kernelsu.getKernelInfo
import me.weishu.kernelsu.ui.screen.home.HomeUiState
import me.weishu.kernelsu.ui.screen.home.SystemInfo
import me.weishu.kernelsu.ui.screen.home.getManagerVersion
import me.weishu.kernelsu.ui.screen.home.toRoman
import me.weishu.kernelsu.ui.screen.home.LatestKsuDriverInfo
import me.weishu.kernelsu.ui.util.checkNewVersion
import me.weishu.kernelsu.ui.util.getModuleCount
import me.weishu.kernelsu.ui.util.getSELinuxStatusRaw
import me.weishu.kernelsu.ui.util.getSuperuserCount
import me.weishu.kernelsu.ui.util.module.LatestVersionInfo
import me.weishu.kernelsu.ui.util.resolveDeviceName
import me.weishu.kernelsu.ui.util.rootAvailable
import me.weishu.kernelsu.ui.util.getRootShell

class HomeViewModel(
    private val settingsRepo: SettingsRepository = SettingsRepositoryImpl()
) : ViewModel() {

    private companion object {
        const val UPDATE_CHECK_INTERVAL_MILLIS = 60 * 60 * 1_000L
        const val UPDATE_RETRY_INTERVAL_MILLIS = 5 * 60 * 1_000L
    }

    private val prefs = ksuApp.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "app_icon_mode" -> _uiState.update { it.copy(appName = buildState().appName) }
            "classic_ui" -> _uiState.update { it.copy(classicUi = buildState().classicUi) }
        }
    }

    private val _uiState = MutableStateFlow(buildState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var updateCheckInProgress = false
    private var nextUpdateCheckAt = 0L

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    override fun onCleared() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        super.onCleared()
    }

    private var cachedDriverInfo: LatestKsuDriverInfo? = null
    private var cachedDriverInfoTime: Long = 0

    fun refresh() {
        viewModelScope.launch {
            val baseState = withContext(Dispatchers.IO) { buildState() }
            _uiState.update { baseState.copy(latestVersionInfo = it.latestVersionInfo) }
            if (!baseState.checkUpdateEnabled || updateCheckInProgress ||
                SystemClock.elapsedRealtime() < nextUpdateCheckAt
            ) return@launch

            updateCheckInProgress = true
            try {
                val latestVersionInfo = checkNewVersion()
                val interval = if (latestVersionInfo.versionCode > 0) {
                    _uiState.update { it.copy(latestVersionInfo = latestVersionInfo) }
                    UPDATE_CHECK_INTERVAL_MILLIS
                } else {
                    UPDATE_RETRY_INTERVAL_MILLIS
                }
                nextUpdateCheckAt = SystemClock.elapsedRealtime() + interval
            } finally {
                updateCheckInProgress = false
            }
            val checkKsuDriverUpdate = prefs.getBoolean("check_ksu_driver_update", true)
            if (baseState.isManager && baseState.ksuVersion != null && checkKsuDriverUpdate) {
                val now = System.currentTimeMillis()
                val cacheValid = cachedDriverInfo != null && (now - cachedDriverInfoTime) < 30 * 60 * 1000
                val driverInfo = if (cacheValid) {
                    cachedDriverInfo!!
                } else {
                    withContext(Dispatchers.IO) { fetchLatestKsuDriverInfo(baseState.kernelVersion.toString()) }.also {
                        if (it.tag.isNotEmpty() && it.driverVersion > 0) {
                            cachedDriverInfo = it
                            cachedDriverInfoTime = now
                        }
                    }
                }
                _uiState.update { it.copy(latestKsuDriverInfo = driverInfo) }
            }
        }
    }

    private fun fetchLatestKsuDriverInfo(kernelVersionStr: String): LatestKsuDriverInfo {
        return runCatching {
            val majorMinor = Regex("(\\d+\\.\\d+)").find(kernelVersionStr)?.groupValues?.get(1) ?: return@runCatching LatestKsuDriverInfo()
            val releasesArray = JSONArray(fetchUrlText("https://api.github.com/repos/midori01/gki_ksu_workflow/releases?per_page=20"))
            val dateTagRegex = Regex("^\\d{8}-\\d{4}-\\d+\\.\\d+$")
            var matchedObj: JSONObject? = null
            var matchedTag = ""
            for (i in 0 until releasesArray.length()) {
                val obj = releasesArray.optJSONObject(i) ?: continue
                val tag = obj.optString("tag_name")
                if (tag.endsWith("-$majorMinor") && dateTagRegex.matches(tag) && tag > matchedTag) {
                    matchedTag = tag
                    matchedObj = obj
                }
            }
            if (matchedTag.isEmpty() || matchedObj == null) return@runCatching LatestKsuDriverInfo()
            val releaseUrl = "https://github.com/midori01/gki_ksu_workflow/releases/tag/$matchedTag"
            val body = matchedObj.optString("body").ifEmpty {
                JSONObject(fetchUrlText("https://api.github.com/repos/midori01/gki_ksu_workflow/releases/tags/$matchedTag")).optString("body")
            }
            val driverVersion = Regex("KSU Driver[^0-9]*(\\d+)").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            LatestKsuDriverInfo(tag = matchedTag, driverVersion = driverVersion, releaseUrl = releaseUrl)
        }.getOrDefault(LatestKsuDriverInfo())
    }

    private fun getSocInfo(): String {
        return try {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            val manufacturer = (method.invoke(null, "ro.soc.manufacturer", null) as? String)?.trim()
            val model = (method.invoke(null, "ro.soc.model", null) as? String)?.trim()

            when {
                !manufacturer.isNullOrEmpty() && !model.isNullOrEmpty() ->
                    "$manufacturer $model"
                !manufacturer.isNullOrEmpty() -> manufacturer
                !model.isNullOrEmpty() -> model
                else -> ""
            }
        } catch (e: Exception) {
            ""
        }
    }

    private fun buildState(): HomeUiState {
        val prefs = ksuApp.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val classicUi = prefs.getBoolean("classic_ui", false)
        val appIconMode = prefs.getInt("app_icon_mode", 0)
        val appName = when (appIconMode) {
            1 -> ksuApp.getString(R.string.app_name_kowsu)
            2 -> ksuApp.getString(R.string.app_name_official)
            else -> ksuApp.getString(R.string.app_name_midorisu)
        }
        val kernelVersion = getKernelVersion()
        val (isGki2, localVersion) = if (checkShell) {
            getKernelInfo().also { cachedKernelInfo = it }
        } else {
            cachedKernelInfo
        }
        val isManager = Natives.isManager
        val ksuVersion = if (isManager) Natives.version else null
        val kernelUAPIVersion = if (isManager) Natives.kernelUAPIVersion else null
        val managerUAPIVersion = Natives.managerUAPIVersion
        val lkmMode = ksuVersion?.let { if (kernelVersion.isGKI()) Natives.isLkmMode else null }
        val isRootAvailable = rootAvailable()
        val managerVersion = getManagerVersion(ksuApp)
        val codename = when (Build.VERSION.SDK_INT) {
            37 -> "Cinnamon Bun"
            36 -> "Baklava"
            35 -> "Vanilla Ice Cream"
            34 -> "Upside Down Cake"
            33 -> "Tiramisu"
            32 -> "Snow Cone v2"
            31 -> "Snow Cone"
            30 -> "Red Velvet Cake"
            29 -> "Q"
            else -> ""
        }

        val (rekernelVersion, rekernelLabel) = if (isManager && ksuVersion != null) {
            runCatching {
                val reV = com.topjohnwu.superuser.ShellUtils.fastCmd(
                    getRootShell(true),
                    "grep 'Re:Kernel v' /data/adb/ksu/log/dmesg.log | head -1 | sed 's/.*\\(v[0-9.]*\\).*/\\1/'"
                ).trim()
                val reXV = com.topjohnwu.superuser.ShellUtils.fastCmd(
                    getRootShell(true),
                    "grep 'ReKernel-X] Version' /data/adb/ksu/log/dmesg.log | head -1 | sed 's/.*Version \\([^ ]*\\).*/\\1/'"
                ).trim()
                val hasRe = reV.isNotEmpty()
                val hasReX = reXV.isNotEmpty()
                val ver = when {
                    hasRe && hasReX -> "$reV | RKX $reXV"
                    hasRe -> reV
                    hasReX -> reXV
                    else -> ""
                }
                val lbl = when {
                    hasRe && hasReX -> ksuApp.getString(R.string.home_rekernel_version)
                    hasRe -> ksuApp.getString(R.string.home_rekernel_version)
                    hasReX -> ksuApp.getString(R.string.home_rekernel_x_version)
                    else -> ksuApp.getString(R.string.home_rekernel_version)
                }
                ver to lbl
            }.getOrDefault("" to ksuApp.getString(R.string.home_rekernel_version))
        } else {
            "" to ksuApp.getString(R.string.home_rekernel_version)
        }

        return HomeUiState(
            appName = appName,
            classicUi = classicUi,
            kernelVersion = kernelVersion,
            ksuVersion = ksuVersion,
            lkmMode = lkmMode,
            isLkmBundled = lkmMode == true && Natives.isLkmBundled,
            isManager = isManager,
            isManagerPrBuild = BuildConfig.IS_PR_BUILD,
            isKernelPrBuild = Natives.isPrBuild,
            requiresNewKernel = false,
            requiresNewManager = false,
            kernelUAPIVersion = kernelUAPIVersion,
            managerUAPIVersion = managerUAPIVersion,
            isRootAvailable = isRootAvailable,
            isSafeMode = Natives.isSafeMode,
            isLateLoadMode = Natives.isLateLoadMode,
            checkUpdateEnabled = settingsRepo.checkUpdate,
            latestVersionInfo = LatestVersionInfo(),
            currentManagerVersionCode = managerVersion.versionCode,
            superuserCount = getSuperuserCount(),
            moduleCount = getModuleCount(),
            kernelModuleCount = if (isManager && ksuVersion != null) {
                runCatching {
                    com.topjohnwu.superuser.ShellUtils.fastCmd(
                        getRootShell(true),
                        "lsmod | wc -l"
                    ).trim().toIntOrNull()?.minus(1) ?: 0
                }.getOrDefault(0)
            } else 0,
            systemInfo = SystemInfo(
                kernelVersion = runCatching {
                    val result = com.topjohnwu.superuser.ShellUtils.fastCmd(
                        getRootShell(true),
                        "cat /proc/version"
                    ).trim()
                    if (result.isNotEmpty()) {
                        val afterPrefix = result.removePrefix("Linux version ")
                        val versionPart = afterPrefix.substringBefore(" (")
                        val userHost = Regex("\\(([^)]+)\\)").find(afterPrefix)?.groupValues?.get(1) ?: ""
                        val buildIndex = afterPrefix.lastIndexOf(") #")
                        val buildPart = if (buildIndex >= 0) {
                            afterPrefix.substring(buildIndex + 2).replace("SMP PREEMPT ", "")
                        } else ""
                        if (buildPart.isNotEmpty()) {
                            "$versionPart\n$buildPart ($userHost)"
                        } else {
                            versionPart
                        }
                    } else {
                        Os.uname().release
                    }
                }.getOrDefault(Os.uname().release),
                managerVersion = "${managerVersion.versionName} (${managerVersion.versionCode}-${managerUAPIVersion.toRoman()})",
                deviceModel = resolveDeviceName(),
                socInfo = getSocInfo(),
                fingerprint = Build.FINGERPRINT,
                androidVersion = if (codename.isNotEmpty()) {
                    "${Build.VERSION.RELEASE} (${codename}, SDK ${Build.VERSION.SDK_INT})"
                } else {
                    "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
                },
                securityPatch = Build.VERSION.SECURITY_PATCH,
                hookType = if (isManager && ksuVersion != null) {
                    val nativeHookType = Natives.getHookType()
                    if (nativeHookType.isNotEmpty() && nativeHookType != "Unknown" && nativeHookType != "N/A") {
                        nativeHookType
                    } else {
                        fun checkKconfig(option: String): Boolean {
                            val result = runCatching {
                                com.topjohnwu.superuser.ShellUtils.fastCmd(
                                    getRootShell(true),
                                    "zcat /proc/config.gz 2>/dev/null | grep -c '$option=y'"
                                )
                            }.getOrDefault("0")
                            return result.trim() != "0"
                        }
                        
                        val hasSusfs = checkKconfig("CONFIG_KSU_SUSFS")
                        val hasKprobesKsud = checkKconfig("CONFIG_KSU_KPROBES_KSUD")
                        val hasLsmSecurityHooks = checkKconfig("CONFIG_KSU_LSM_SECURITY_HOOKS")
                        
                        when {
                            checkKconfig("CONFIG_KSU_HACK_ARM64_BRANCH_LINK") -> "Branch with Link Hijack"
                            checkKconfig("CONFIG_KSU_TAMPER_SYSCALL_TABLE") -> "Syscall Table Tamper"
                            checkKconfig("CONFIG_KSU_MANUAL_HOOK") -> "Manual"
                            checkKconfig("CONFIG_KSU_TRACEPOINT_HOOK") -> "Tracepoint"
                            hasSusfs && hasKprobesKsud -> "De-inlined SUSFS / Hybrid"
                            hasSusfs && hasLsmSecurityHooks && !hasKprobesKsud -> "De-inlined SUSFS / Manual"
                            hasSusfs && !hasKprobesKsud && !hasLsmSecurityHooks -> "Inline"
                            checkKconfig("CONFIG_KPROBES") || checkKconfig("CONFIG_HAVE_SYSCALL_TRACEPOINTS") -> "Hybrid"
                            else -> "Manual"
                        }
                    }
                } else "N/A",
                selinuxStatus = getSELinuxStatusRaw(),
                seccompStatus = runCatching {
                    Os.prctl(21 /* PR_GET_SECCOMP */, 0, 0, 0, 0)
                }.getOrDefault(-1),
                susfsVersion = if (isManager && ksuVersion != null) Natives.getSusFSVersion() else "",
                droidspacesVersion = if (isManager && ksuVersion != null) {
                    runCatching {
                        val result = com.topjohnwu.superuser.ShellUtils.fastCmd(
                            getRootShell(true),
                            "grep '^version=' /data/adb/modules/droidspaces/module.prop | head -1 | cut -d= -f2"
                        ).trim()
                        if (result.isNotEmpty()) result else ""
                    }.getOrDefault("")
                } else "",
                rekernelVersion = rekernelVersion,
                rekernelLabel = rekernelLabel,
                driverName = if (isManager && ksuVersion != null) {
                    val nativeDriver = Natives.getDriverName()
                    when {
                        nativeDriver.isNotEmpty() -> nativeDriver
                        lkmMode == true && (lkmVariant == "xxKSU" || Natives.lkmVariant == "xxKSU") -> "backslashxx"
                        lkmMode == true && isLkmBundled -> "KOWX712"
                        else -> ""
                    }
                } else "",
                oemUnlock = runCatching {
                    val result = com.topjohnwu.superuser.ShellUtils.fastCmd(
                        getRootShell(true),
                        "dumpsys persistent_data_block 2>/dev/null | grep 'OEM unlock state' | awk '{print \$NF}'"
                    ).trim()
                    when (result) {
                        "true" -> "Unlocked"
                        "false" -> "Locked"
                        else -> ""
                    }
                }.getOrDefault(""),
            ),
            latestKsuDriverInfo = LatestKsuDriverInfo(),
            isGki2 = isGki2,
            localVersion = localVersion,
        )
    }
}
