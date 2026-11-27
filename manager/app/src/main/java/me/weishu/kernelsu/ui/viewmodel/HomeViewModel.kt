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
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import me.weishu.kernelsu.BuildConfig
import me.weishu.kernelsu.Natives
import me.weishu.kernelsu.data.repository.SettingsRepository
import me.weishu.kernelsu.data.repository.SettingsRepositoryImpl
import me.weishu.kernelsu.data.repository.SusfsRepositoryImpl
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
import me.weishu.kernelsu.ui.util.listModules
import me.weishu.kernelsu.ui.util.module.LatestVersionInfo
import me.weishu.kernelsu.ui.util.resolveDeviceName
import me.weishu.kernelsu.ui.util.rootAvailable
import me.weishu.kernelsu.ui.util.CrashLogHelper
import me.weishu.kernelsu.ui.util.PendingRebootHelper
import me.weishu.kernelsu.ui.util.createRootShell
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
            "app_icon_mode" -> _uiState.update { it.copy(appName = buildState(checkShell = false).appName) }
            "modern_bento", "classic_ui" -> {
                val state = buildState(checkShell = false)
                _uiState.update { it.copy(modernBento = state.modernBento, classicUi = state.classicUi) }
            }
            CrashLogHelper.PREF_LAST_READ_CRASH -> {
                lastExtras = lastExtras?.copy(hasCrashLog = false)
                _uiState.update { it.copy(hasCrashLog = false) }
            }
        }
    }

    @Volatile
    private var cachedKernelInfo: Pair<Boolean, String> = false to ""
    private val _uiState = MutableStateFlow(buildState(checkShell = false))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var updateCheckInProgress = false
    private var nextUpdateCheckAt = 0L

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    override fun onCleared() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        extrasJob?.cancel()
        extrasJob = null
        val shell = extrasShell
        extrasShell = null
        if (shell != null) {
            CoroutineScope(Dispatchers.IO).launch {
                val _ = runCatching { shell.close() }
            }
        }
        super.onCleared()
    }

    private var cachedDriverInfo: LatestKsuDriverInfo? = null
    private var cachedDriverInfoTime: Long = 0

    // Probes that can be slow or never return on some devices (pstore scan, config.gz, dumpsys)
    // run on a dedicated shell after the base state is published, so a stuck command can neither
    // hold the home screen on its placeholder state nor block the shared root shells.
    @Volatile
    private var extrasShell: Shell? = null
    private var extrasJob: Job? = null
    private var lastExtras: HomeExtras? = null

    fun refresh() {
        viewModelScope.launch {
            val baseState = withContext(Dispatchers.IO) { buildState() }
            _uiState.update { current ->
                val withExtras = lastExtras?.let { extras -> baseState.withExtras(extras) } ?: baseState
                withExtras.copy(latestVersionInfo = current.latestVersionInfo)
            }
            refreshExtras(baseState.isManager && baseState.ksuVersion != null)
            if (baseState.checkUpdateEnabled && !updateCheckInProgress &&
                SystemClock.elapsedRealtime() >= nextUpdateCheckAt
            ) {
                updateCheckInProgress = true
                try {
                    val latestVersionInfo = withContext(Dispatchers.IO) { checkNewVersion() }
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

    private fun refreshExtras(ksuActive: Boolean) {
        if (extrasJob?.isCompleted == false) return
        extrasJob = viewModelScope.launch {
            val extras = withContext(Dispatchers.IO) {
                runCatching { buildExtras(ksuActive) }.getOrNull()
            } ?: return@launch
            lastExtras = extras
            _uiState.update { it.withExtras(extras) }
        }
    }

    private fun HomeUiState.withExtras(extras: HomeExtras) = copy(
        hasCrashLog = extras.hasCrashLog,
        systemInfo = systemInfo.copy(
            hookType = extras.hookType ?: systemInfo.hookType,
            droidspacesVersion = extras.droidspacesVersion,
            rekernelVersion = extras.rekernelVersion,
            rekernelLabel = extras.rekernelLabel,
            oemUnlock = extras.oemUnlock,
        ),
    )

    fun markCrashLogAsRead() {
        lastExtras = lastExtras?.copy(hasCrashLog = false)
        _uiState.update { it.copy(hasCrashLog = false) }
        viewModelScope.launch(Dispatchers.IO) {
            CrashLogHelper.markCrashAsRead(ksuApp)
        }
    }

    private fun fetchUrlText(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "KernelSU/${BuildConfig.VERSION_CODE}")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code")
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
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

    private fun nativeHookType(): String? =
        Natives.getHookType().takeIf { it.isNotEmpty() && it != "Unknown" && it != "N/A" }

    private fun formatKernelVersion(procVersion: String): String {
        if (procVersion.isNotEmpty()) {
            val afterPrefix = procVersion.removePrefix("Linux version ")
            val versionPart = afterPrefix.substringBefore(" (")
            val userHost = Regex("\\(([^)]+)\\)").find(afterPrefix)?.groupValues?.get(1) ?: ""
            val buildIndex = afterPrefix.lastIndexOf(") #")
            val buildPart = if (buildIndex >= 0) {
                afterPrefix.substring(buildIndex + 2).replace("SMP PREEMPT ", "")
            } else ""
            return if (buildPart.isNotEmpty()) {
                "$versionPart\n$buildPart ($userHost)"
            } else {
                versionPart
            }
        }
        // /proc/version needs root, but uname still carries the build stamp
        val uname = Os.uname()
        val buildPart = uname.version.replace("SMP PREEMPT ", "")
        return if (buildPart.isNotEmpty()) "${uname.release}\n$buildPart" else uname.release
    }

    private fun buildExtras(ksuActive: Boolean): HomeExtras {
        val shell = extrasShell?.takeIf { it.isAlive } ?: createRootShell(true).also { extrasShell = it }

        val (rekernelVersion, rekernelLabel) = if (ksuActive) {
            runCatching {
                val reV = com.topjohnwu.superuser.ShellUtils.fastCmd(
                    shell,
                    "grep 'Re:Kernel v' /data/adb/ksu/log/dmesg.log | head -1 | sed 's/.*\\(v[0-9.]*\\).*/\\1/'"
                ).trim()
                val reXV = com.topjohnwu.superuser.ShellUtils.fastCmd(
                    shell,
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

        return HomeExtras(
            rekernelVersion = rekernelVersion,
            rekernelLabel = rekernelLabel,
            hasCrashLog = ksuActive && CrashLogHelper.hasUnreadCrash(ksuApp, shell),
            hookType = if (ksuActive && nativeHookType() == null) kconfigHookType(shell) else null,
            droidspacesVersion = if (ksuActive) {
                runCatching {
                    val result = com.topjohnwu.superuser.ShellUtils.fastCmd(
                        shell,
                        "grep '^version=' /data/adb/modules/droidspaces/module.prop | head -1 | cut -d= -f2"
                    ).trim()
                    if (result.isNotEmpty()) result else ""
                }.getOrDefault("")
            } else "",
            oemUnlock = runCatching {
                val result = com.topjohnwu.superuser.ShellUtils.fastCmd(
                    shell,
                    "dumpsys persistent_data_block 2>/dev/null | grep 'OEM unlock state' | awk '{print \$NF}'"
                ).trim()
                when (result) {
                    "true" -> "Unlocked"
                    "false" -> "Locked"
                    else -> ""
                }
            }.getOrDefault(""),
        )
    }

    private fun kconfigHookType(shell: Shell): String? {
        // xx logs "branch_link: done! faccessat: ok newfstatat: ok execve: ok" early in boot, the
        // results its ioctl counts as "Branch Link N/3"; ksud keeps this boot's dmesg in its log dir,
        // while the live ring buffer has often rotated that line out
        fun branchLinkHookType(): String {
            val line = runCatching {
                com.topjohnwu.superuser.ShellUtils.fastCmd(
                    shell,
                    "f=/data/adb/ksu/log/dmesg.log; if [ -f \$f ]; then grep -m1 'branch_link: done!' \$f; " +
                        "else dmesg 2>/dev/null | grep -m1 'branch_link: done!'; fi"
                )
            }.getOrDefault("")
            val results = Regex(": (ok|fail)\\b").findAll(line.substringAfter("done!", ""))
                .map { it.groupValues[1] }.toList()
            return if (results.isEmpty()) "Branch Link" else "Branch Link ${results.count { it == "ok" }}/${results.size}"
        }

        // An LKM brings its own hooks, which the stock kernel's config knows nothing about;
        // an upstream xx LKM lacks the hook type ioctl, so look at its symbols instead
        // fastCmd keeps only the last output line, so awk prints a single verdict
        val lkmHook = runCatching {
            com.topjohnwu.superuser.ShellUtils.fastCmd(
                shell,
                "grep -F '[kernelsu]' /proc/kallsyms 2>/dev/null | " +
                    "awk '\$3 == \"bl_hack_init_thread\" { bl = 1 } \$3 == \"hook_aarch64_execve\" { sct = 1 } " +
                    "END { if (bl) print \"bl\"; else if (sct) print \"sct\" }'"
            )
        }.getOrDefault("").trim()
        when (lkmHook) {
            "bl" -> return branchLinkHookType()
            "sct" -> return "Syscall Table Tamper"
        }

        val out = ArrayList<String>()
        val ok = runCatching {
            shell.newJob()
                .add("zcat /proc/config.gz 2>/dev/null || gzip -dc /proc/config.gz 2>/dev/null")
                .to(out, null)
                .exec()
                .isSuccess
        }.getOrDefault(false)
        if (!ok || out.isEmpty()) return null

        val enabledKeys = HashSet<String>()
        val definedSymbols = HashSet<String>()
        for (rawLine in out) {
            val line = rawLine.trim()
            if (line.startsWith("CONFIG_")) {
                val eqIdx = line.indexOf('=')
                if (eqIdx > 0) {
                    val key = line.substring(0, eqIdx)
                    definedSymbols.add(key)
                    if (line.substring(eqIdx + 1) == "y") {
                        enabledKeys.add(key)
                    }
                }
            } else if (line.startsWith("# CONFIG_") && line.endsWith(" is not set")) {
                definedSymbols.add(line.removePrefix("# ").removeSuffix(" is not set"))
            }
        }
        if (definedSymbols.isEmpty()) return null

        fun checkKconfig(option: String) = option in enabledKeys

        // Also true for "# CONFIG_X is not set", i.e. the kernel's Kconfig defines X
        fun hasKconfigSymbol(option: String) = option in definedSymbols

        val hasSusfs = checkKconfig("CONFIG_KSU_SUSFS")

        // Same names the hook type ioctl of each kernel reports
        return when {
            // xx (KSU_LSM_SECURITY_HOOKS is only defined there)
            checkKconfig("CONFIG_KSU_HACK_ARM64_BRANCH_LINK") -> branchLinkHookType()
            checkKconfig("CONFIG_KSU_TAMPER_SYSCALL_TABLE") -> "Syscall Table Tamper"
            checkKconfig("CONFIG_KSU_KPROBES_KSUD") -> if (hasSusfs) "De-inlined SUSFS / Hybrid" else "Hybrid"
            hasKconfigSymbol("CONFIG_KSU_LSM_SECURITY_HOOKS") -> if (hasSusfs) "De-inlined SUSFS / Manual" else "Manual"
            // ReSukiSU
            checkKconfig("CONFIG_KSU_TRACEPOINT_HOOK") -> "Tracepoint Syscall Redirect"
            checkKconfig("CONFIG_KSU_MANUAL_HOOK") -> "Manual"
            // official, kow and next redirect syscalls from the sys_enter tracepoint
            hasSusfs -> "Inline"
            checkKconfig("CONFIG_HAVE_SYSCALL_TRACEPOINTS") -> "Tracepoint"
            else -> "Kprobes"
        }
    }

    private fun buildState(checkShell: Boolean = true): HomeUiState {
        val prefs = ksuApp.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val modernBento = prefs.getBoolean("modern_bento", !prefs.getBoolean("classic_ui", false))
        val classicUi = !modernBento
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
        val isLkmBundled = lkmMode == true && Natives.isLkmBundled
        val lkmVariant = if (lkmMode == true && !isLkmBundled) Natives.lkmVariant else null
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

        val modulesJson = if (checkShell) listModules() else "[]"

        return HomeUiState(
            appName = appName,
            modernBento = modernBento,
            classicUi = classicUi,
            kernelVersion = kernelVersion,
            ksuVersion = ksuVersion,
            lkmMode = lkmMode,
            isLkmBundled = isLkmBundled,
            lkmVariant = lkmVariant,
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
            moduleCount = if (checkShell) getModuleCount(modulesJson) else 0,
            pendingReboot = if (checkShell) PendingRebootHelper.compute(ksuApp, modulesJson) else emptyList(),
            kernelModuleCount = if (checkShell && isManager && ksuVersion != null) {
                runCatching {
                    com.topjohnwu.superuser.ShellUtils.fastCmd(
                        getRootShell(true),
                        "lsmod | wc -l"
                    ).trim().toIntOrNull()?.minus(1) ?: 0
                }.getOrDefault(0)
            } else 0,
            systemInfo = SystemInfo(
                kernelVersion = formatKernelVersion(
                    if (checkShell) {
                        runCatching {
                            com.topjohnwu.superuser.ShellUtils.fastCmd(
                                getRootShell(true),
                                "cat /proc/version"
                            ).trim()
                        }.getOrDefault("")
                    } else ""
                ),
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
                hookType = if (isManager && ksuVersion != null) nativeHookType() ?: "N/A" else "N/A",
                selinuxStatus = getSELinuxStatusRaw(),
                seccompStatus = runCatching {
                    Os.prctl(21 /* PR_GET_SECCOMP */, 0, 0, 0, 0)
                }.getOrDefault(-1),
                susfsVersion = if (isManager && ksuVersion != null) {
                    val nativeVer = Natives.getSusFSVersion()
                    // "Not supported" means no built-in SUSFS, which an LKM may still provide
                    if ((nativeVer.isBlank() || nativeVer == "Not supported") && checkShell) {
                        runCatching {
                            runBlocking(Dispatchers.IO) {
                                SusfsRepositoryImpl().getStatus().version
                            }
                        }.getOrDefault("")
                    } else {
                        nativeVer
                    }
                } else "",
                droidspacesVersion = "",
                rekernelVersion = "",
                rekernelLabel = ksuApp.getString(R.string.home_rekernel_version),
                driverName = if (isManager && ksuVersion != null) {
                    val nativeDriver = Natives.getDriverName()
                    when {
                        nativeDriver.isNotEmpty() -> nativeDriver
                        lkmMode == true && (lkmVariant == "xxKSU" || Natives.lkmVariant == "xxKSU") -> "backslashxx"
                        lkmMode == true && isLkmBundled -> "KOWX712"
                        else -> ""
                    }
                } else "",
                oemUnlock = "",
            ),
            latestKsuDriverInfo = LatestKsuDriverInfo(),
            isGki2 = isGki2,
            localVersion = localVersion,
        )
    }

    private data class HomeExtras(
        val rekernelVersion: String,
        val rekernelLabel: String,
        val hasCrashLog: Boolean,
        // null keeps the hook type reported by the driver
        val hookType: String?,
        val droidspacesVersion: String,
        val oemUnlock: String,
    )
}
