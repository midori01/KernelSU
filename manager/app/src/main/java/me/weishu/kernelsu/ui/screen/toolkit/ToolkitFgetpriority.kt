package me.weishu.kernelsu.ui.screen.toolkit

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import me.weishu.kernelsu.R
import me.weishu.kernelsu.ui.LocalUiMode
import me.weishu.kernelsu.ui.UiMode
import me.weishu.kernelsu.ui.component.ObserveAsEvents
import me.weishu.kernelsu.ui.component.material.ExpressiveToggleButton
import me.weishu.kernelsu.ui.navigation3.LocalNavigator
import me.weishu.kernelsu.ui.navigation3.Route
import me.weishu.kernelsu.ui.screen.susfs.AppSelectMaterial
import me.weishu.kernelsu.ui.screen.susfs.AppSelectMiuix
import me.weishu.kernelsu.ui.screen.susfs.StringSetSaver
import me.weishu.kernelsu.ui.screen.susfs.SusfsAppItem
import me.weishu.kernelsu.ui.util.ToolkitFgetpriorityExternal
import me.weishu.kernelsu.ui.util.ToolkitFgetpriorityMode
import me.weishu.kernelsu.ui.viewmodel.ToolkitViewModel
import top.yukonga.miuix.kmp.basic.TabRowWithContour

@Composable
internal fun ToolkitFgetpriorityScreen() {
    val model = viewModel<ToolkitViewModel>()
    val state by model.uiState.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    ObserveAsEvents(model.mutationErrors, Lifecycle.State.RESUMED) {
        Toast.makeText(context, it, Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(model) { model.refresh(ToolkitPage.Main) }

    val fgp = state.status?.fgetpriority
    var mode by rememberSaveable { mutableStateOf(ToolkitFgetpriorityMode.Off) }
    var hidden by rememberSaveable(stateSaver = StringSetSaver) { mutableStateOf(emptySet()) }
    var visible by rememberSaveable(stateSaver = StringSetSaver) { mutableStateOf(emptySet()) }
    var initialized by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(fgp) {
        if (fgp != null && !initialized) {
            mode = fgp.mode
            hidden = fgp.hidden.toSet()
            visible = fgp.visible.toSet()
            initialized = true
        }
    }

    // Kernel uids for apps of the main user; saved packages that were uninstalled keep a row so they can be unchecked
    val saved = if (mode == ToolkitFgetpriorityMode.Selected) fgp?.hidden else fgp?.visible
    val apps = remember(state.apps, state.appsLoaded, saved) {
        val installed = state.apps.filter { it.info.uid in 10000..19999 }.distinctBy { it.info.packageName }.map {
            SusfsAppItem(
                label = it.label,
                packageName = it.info.packageName,
                packageInfo = PackageInfo().apply { packageName = it.info.packageName; applicationInfo = it.info },
                system = it.info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                uid = it.info.uid,
            )
        }
        if (!state.appsLoaded) return@remember installed
        val names = installed.mapTo(HashSet()) { it.packageName }
        installed + (saved.orEmpty().toSet() - names).map {
            SusfsAppItem(it, it, PackageInfo().apply { packageName = it }, system = false, uid = -1, installed = false)
        }
    }

    // Leave once applied, unless edited meanwhile; on failure stay and let the error toast show
    var applied by remember { mutableStateOf<Triple<ToolkitFgetpriorityMode, Set<String>, Set<String>>?>(null) }
    LaunchedEffect(applied) {
        if (applied == Triple(mode, hidden, visible) && navigator.current() == Route.ToolkitFgetpriority) navigator.pop()
    }

    val title = stringResource(R.string.toolkit_fgetpriority)
    val hint = listOfNotNull(
        stringResource(
            when (mode) {
                ToolkitFgetpriorityMode.Off -> R.string.toolkit_fgetpriority_off_hint
                ToolkitFgetpriorityMode.Selected -> R.string.toolkit_fgetpriority_selected_hint
                ToolkitFgetpriorityMode.All -> R.string.toolkit_fgetpriority_all_hint
            },
        ),
        fgetpriorityExternalHint(fgp?.external),
    ).joinToString("\n").takeIf { initialized }
    val showList = initialized && mode != ToolkitFgetpriorityMode.Off
    val loading = !initialized || (showList && !state.appsLoaded)
    val canSave = !loading && state.status?.features?.fgetpriority == true && state.controlsEnabled
    val selected = if (mode == ToolkitFgetpriorityMode.Selected) hidden else visible
    val select: (Set<String>) -> Unit = { if (mode == ToolkitFgetpriorityMode.Selected) hidden = it else visible = it }
    val save: () -> Unit = {
        val target = Triple(mode, hidden, visible)
        applied = null
        model.setFgetpriority(mode, hidden, visible) { applied = target }
    }
    val header: (@Composable () -> Unit)? = if (initialized) {
        { FgetpriorityModeSelector(mode) { mode = it } }
    } else null
    when (LocalUiMode.current) {
        UiMode.Miuix -> AppSelectMiuix(
            title = title, apps = apps, selected = selected, onSelectedChange = select, loading = loading,
            canSave = canSave, onBack = { navigator.pop() }, onSave = save, hint = hint, showList = showList, header = header,
        )
        else -> AppSelectMaterial(
            title = title, apps = apps, selected = selected, onSelectedChange = select, loading = loading,
            canSave = canSave, onBack = { navigator.pop() }, onSave = save, hint = hint, showList = showList, header = header,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FgetpriorityModeSelector(mode: ToolkitFgetpriorityMode, onChange: (ToolkitFgetpriorityMode) -> Unit) {
    val modes = ToolkitFgetpriorityMode.entries
    val labels = listOf(
        stringResource(R.string.toolkit_fgetpriority_off),
        stringResource(R.string.toolkit_fgetpriority_selected),
        stringResource(R.string.toolkit_fgetpriority_all),
    )
    if (toolkitMiuix) {
        TabRowWithContour(labels, mode.ordinal, { onChange(modes[it]) }, Modifier.padding(vertical = 6.dp))
        return
    }
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        modes.forEachIndexed { index, item ->
            ExpressiveToggleButton(
                checked = mode == item,
                onCheckedChange = { checked ->
                    if (checked) {
                        haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                        onChange(item)
                    }
                },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) {
                Text(labels[index], maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun fgetpriorityExternalLabel(external: ToolkitFgetpriorityExternal?, supported: Boolean): String? {
    external ?: return null
    val label = external.module?.let { stringResource(R.string.toolkit_fgetpriority_module, it) }
        ?: stringResource(R.string.toolkit_fgetpriority_builtin)
    return if (supported) label else stringResource(R.string.toolkit_fgetpriority_external_all, label)
}

@Composable
internal fun fgetpriorityExternalHint(external: ToolkitFgetpriorityExternal?): String? {
    external ?: return null
    return external.module?.let { stringResource(R.string.toolkit_fgetpriority_module_hint, it) }
        ?: stringResource(R.string.toolkit_fgetpriority_builtin_hint)
}
