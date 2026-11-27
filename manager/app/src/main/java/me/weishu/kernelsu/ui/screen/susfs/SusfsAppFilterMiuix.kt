package me.weishu.kernelsu.ui.screen.susfs

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.weishu.kernelsu.R
import me.weishu.kernelsu.ui.component.AppIconImage
import me.weishu.kernelsu.ui.component.SearchStatus
import me.weishu.kernelsu.ui.component.miuix.SearchPager
import me.weishu.kernelsu.ui.component.miuix.searchPageModifier
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun SusfsAppFilterMiuix(
    kind: SusfsAppFilterKind,
    uiState: SusfsUiState,
    actions: SusfsScreenActions,
) {
    val apps = remember(uiState.apps, uiState.appsLoading, uiState.appFilterPackages(kind)) { uiState.appFilterApps(kind) }
    val initial = uiState.appFilterPackages(kind).takeIf { uiState.configLoaded }
    var selected by rememberSaveable(kind, stateSaver = StringSetSaver) { mutableStateOf(emptySet()) }
    var initialized by rememberSaveable(kind) { mutableStateOf(false) }
    LaunchedEffect(initial) {
        if (initial != null && !initialized) {
            selected = initial.toSet()
            initialized = true
        }
    }
    AppSelectMiuix(
        title = stringResource(kind.titleRes),
        apps = apps,
        selected = selected,
        onSelectedChange = { selected = it },
        loading = uiState.appsLoading || (uiState.loading && !initialized),
        canSave = !uiState.loading && !uiState.appsLoading && !uiState.busy && uiState.configLoaded,
        onBack = actions.onBack,
        onSave = { actions.setAppFilter(kind, selected.toList()) },
    )
}

// App picker shared by the susfs app filters and the toolkit fgetpriority page
@Composable
fun AppSelectMiuix(
    title: String,
    apps: List<SusfsAppItem>,
    selected: Set<String>,
    onSelectedChange: (Set<String>) -> Unit,
    loading: Boolean,
    canSave: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit,
    hint: String? = null,
    showList: Boolean = true,
    header: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()

    var showSystemApps by rememberSaveable { mutableStateOf(false) }

    var searchStatus by remember {
        mutableStateOf(SearchStatus(context.getString(R.string.susfs_search_apps)))
    }

    fun onSearchStatusChange(nextStatus: SearchStatus) {
        searchStatus = nextStatus.copy(
            resultStatus = if (nextStatus.searchText.isBlank()) {
                SearchStatus.ResultStatus.DEFAULT
            } else {
                SearchStatus.ResultStatus.SHOW
            },
        )
    }

    val displayedApps = remember(apps, showSystemApps, searchStatus.searchText, selected) {
        val query = searchStatus.searchText.trim()
        apps
            .asSequence()
            .filter { app ->
                (showSystemApps || !app.system || app.packageName in selected) && app.matches(query)
            }
            .distinctBy { it.packageName }
            .sortedWith(
                compareByDescending<SusfsAppItem> { it.packageName in selected }
                    .thenBy { it.label.lowercase() }
            )
            .toList()
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            modifier = searchStatus.searchPageModifier(),
            topBar = {
                TopAppBar(
                    color = colorScheme.surface,
                    title = title,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            val layoutDirection = LocalLayoutDirection.current
                            Icon(
                                modifier = Modifier.graphicsLayer {
                                    if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                                },
                                imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                                contentDescription = null,
                                tint = colorScheme.onSurface,
                            )
                        }
                    },
                    actions = {
                        if (showList) {
                            IconButton(
                                onClick = {
                                    onSearchStatusChange(searchStatus.copy(current = SearchStatus.Status.EXPANDED))
                                },
                            ) {
                                Icon(
                                    imageVector = MiuixIcons.Symbol.Search.toImageVector(),
                                    contentDescription = searchStatus.label,
                                    tint = colorScheme.onSurface,
                                )
                            }
                        }
                        TextButton(
                            text = stringResource(R.string.susfs_save),
                            onClick = onSave,
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            enabled = canSave,
                        )
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
            popupHost = {},
            contentWindowInsets = WindowInsets.systemBars
                .add(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Horizontal),
        ) { innerPadding ->
            AppListContent(
                apps = displayedApps,
                selectedPackages = selected,
                onTogglePackage = { pkg ->
                    onSelectedChange(if (pkg in selected) selected - pkg else selected + pkg)
                },
                showSystemApps = showSystemApps,
                onToggleShowSystemApps = { showSystemApps = it },
                onSelectPackages = { pkgs, select ->
                    onSelectedChange(if (select) selected + pkgs else selected - pkgs.toSet())
                },
                isLoading = loading,
                listState = listState,
                scrollBehavior = scrollBehavior,
                innerPadding = innerPadding,
                showSystemToggle = true,
                hint = hint,
                showList = showList,
                header = header,
            )
        }

        val searchListContent: @Composable (LazyListState, PaddingValues) -> Unit = { searchListState, searchPadding ->
            AppListContent(
                apps = displayedApps,
                selectedPackages = selected,
                onTogglePackage = { pkg ->
                    onSelectedChange(if (pkg in selected) selected - pkg else selected + pkg)
                },
                showSystemApps = showSystemApps,
                onToggleShowSystemApps = { showSystemApps = it },
                onSelectPackages = { pkgs, select ->
                    onSelectedChange(if (select) selected + pkgs else selected - pkgs.toSet())
                },
                isLoading = loading,
                listState = searchListState,
                innerPadding = searchPadding,
                showSystemToggle = false,
            )
        }
        searchStatus.SearchPager(
            onSearchStatusChange = ::onSearchStatusChange,
            defaultResult = searchListContent,
            result = searchListContent,
        )
    }
}

@Composable
private fun AppListContent(
    apps: List<SusfsAppItem>,
    selectedPackages: Set<String>,
    onTogglePackage: (String) -> Unit,
    showSystemApps: Boolean,
    onToggleShowSystemApps: (Boolean) -> Unit,
    onSelectPackages: (packages: List<String>, select: Boolean) -> Unit,
    isLoading: Boolean,
    listState: LazyListState,
    scrollBehavior: ScrollBehavior? = null,
    innerPadding: PaddingValues = PaddingValues(),
    bottomPadding: Dp = 0.dp,
    showSystemToggle: Boolean = true,
    hint: String? = null,
    showList: Boolean = true,
    header: (@Composable () -> Unit)? = null,
) {
    val layoutDirection = LocalLayoutDirection.current
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .scrollEndHaptic()
            .overScrollVertical()
            .then(
                if (scrollBehavior != null) {
                    Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 12.dp),
        contentPadding = PaddingValues(
            top = innerPadding.calculateTopPadding() + 8.dp,
            start = innerPadding.calculateStartPadding(layoutDirection),
            end = innerPadding.calculateEndPadding(layoutDirection),
            bottom = innerPadding.calculateBottomPadding() + bottomPadding + 24.dp,
        ),
    ) {
        if (header != null) {
            item(key = "header") { header() }
        }
        if (hint != null) {
            item(key = "hint") {
                Text(
                    text = hint,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = colorScheme.onSurfaceVariantSummary,
                    fontSize = 13.sp,
                )
            }
        }
        if (showSystemToggle && showList) {
            item(key = "system_toggle") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp),
                ) {
                    SwitchPreference(
                        title = stringResource(R.string.susfs_show_system_apps),
                        checked = showSystemApps,
                        onCheckedChange = onToggleShowSystemApps,
                    )
                }
            }
        }

        if (isLoading) {
            item(key = "loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    InfiniteProgressIndicator(color = colorScheme.onBackground)
                }
            }
        } else if (showList && apps.isEmpty()) {
            item(key = "empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.susfs_no_rules),
                        color = colorScheme.onSurfaceVariantSummary,
                        fontSize = 15.sp,
                    )
                }
            }
        } else if (showList) {
            // Select all acts on the apps currently listed (search + system filter)
            item(key = "select_all") {
                val visiblePackages = apps.map { it.packageName }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                ) {
                    CheckboxPreference(
                        title = stringResource(R.string.susfs_select_all),
                        checkboxLocation = CheckboxLocation.End,
                        checked = selectedPackages.containsAll(visiblePackages),
                        onCheckedChange = { onSelectPackages(visiblePackages, it) },
                    )
                }
            }
            items(
                items = apps,
                key = { it.packageName },
            ) { app ->
                val isSelected = app.packageName in selectedPackages
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                ) {
                    CheckboxPreference(
                        title = app.label,
                        summary = if (app.installed) {
                            "${app.packageName} · ${app.uid}"
                        } else {
                            "${app.packageName} · ${stringResource(R.string.susfs_app_not_installed)}"
                        },
                        startAction = {
                            AppIconImage(
                                packageInfo = app.packageInfo,
                                label = app.label,
                                modifier = Modifier.size(40.dp),
                            )
                        },
                        checkboxLocation = CheckboxLocation.End,
                        checked = isSelected,
                        holdDownState = isSelected,
                        onCheckedChange = { onTogglePackage(app.packageName) },
                    )
                }
            }
        }
    }
}
