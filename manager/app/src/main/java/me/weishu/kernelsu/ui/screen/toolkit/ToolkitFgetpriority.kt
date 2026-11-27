package me.weishu.kernelsu.ui.screen.toolkit

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import me.weishu.kernelsu.R
import me.weishu.kernelsu.ui.LocalUiMode
import me.weishu.kernelsu.ui.UiMode
import me.weishu.kernelsu.ui.component.ObserveAsEvents
import me.weishu.kernelsu.ui.navigation3.LocalNavigator
import me.weishu.kernelsu.ui.screen.susfs.AppSelectMaterial
import me.weishu.kernelsu.ui.screen.susfs.AppSelectMiuix
import me.weishu.kernelsu.ui.screen.susfs.SusfsAppItem
import me.weishu.kernelsu.ui.util.ToolkitFgetpriorityExternal
import me.weishu.kernelsu.ui.viewmodel.ToolkitViewModel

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
    // Kernel uids for apps of the main user; saved packages that were uninstalled keep a row so they can be unchecked
    val apps = remember(state.apps, state.appsLoaded, fgp?.visible) {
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
        installed + fgp?.visible.orEmpty().filter { it !in names }.map {
            SusfsAppItem(it, it, PackageInfo().apply { packageName = it }, system = false, uid = -1, installed = false)
        }
    }

    // Leave once the saved list is read back; on failure stay and let the error toast show
    var pending by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(pending, state.busy, fgp) {
        val target = pending ?: return@LaunchedEffect
        if (state.busy) return@LaunchedEffect
        pending = null
        if (fgp?.visible?.toSet() == target) navigator.pop()
    }

    val title = stringResource(R.string.toolkit_fgetpriority_visible)
    val hint = listOfNotNull(
        stringResource(R.string.toolkit_fgetpriority_visible_hint),
        fgetpriorityExternalHint(fgp?.external),
    ).joinToString("\n")
    val canSave = fgp != null && state.status?.features?.fgetpriority == true && state.controlsEnabled && pending == null
    val save: (List<String>) -> Unit = { packages ->
        if (fgp != null && model.setFgetpriority(fgp.hide, packages)) pending = packages.toSet()
    }
    when (LocalUiMode.current) {
        UiMode.Miuix -> AppSelectMiuix(
            title = title, apps = apps, initial = fgp?.visible, appsLoading = !state.appsLoaded,
            selectionLoading = fgp == null, canSave = canSave, onBack = { navigator.pop() }, onSave = save, hint = hint,
        )
        else -> AppSelectMaterial(
            title = title, apps = apps, initial = fgp?.visible, appsLoading = !state.appsLoaded,
            selectionLoading = fgp == null, canSave = canSave, onBack = { navigator.pop() }, onSave = save, hint = hint,
        )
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
