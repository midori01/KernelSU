package me.weishu.kernelsu.ui.screen.susfs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.weishu.kernelsu.R
import me.weishu.kernelsu.ui.component.AppIconImage
import me.weishu.kernelsu.ui.component.material.ExpressiveScaffold
import me.weishu.kernelsu.ui.component.material.TopBarBackButton
import me.weishu.kernelsu.ui.component.material.expressiveTopAppBarColors

@Composable
fun SusfsAppFilterMaterial(
    kind: SusfsAppFilterKind,
    uiState: SusfsUiState,
    actions: SusfsScreenActions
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
    AppSelectMaterial(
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSelectMaterial(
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
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }

    val filteredApps = remember(apps, searchQuery, showSystem, selected) {
        apps
            .filter { app ->
                (showSystem || !app.system || app.packageName in selected) && app.matches(searchQuery)
            }
            .sortedWith(
                compareByDescending<SusfsAppItem> { it.packageName in selected }
                    .thenBy { it.label.lowercase() }
            )
    }

    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(
                        text = title,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = { TopBarBackButton(onClick = onBack) },
                actions = {
                    IconButton(
                        onClick = onSave,
                        enabled = canSave
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = stringResource(R.string.susfs_save)
                        )
                    }
                },
                colors = expressiveTopAppBarColors(),
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                scrollBehavior = scrollBehavior
            )
        },
        floatingActionButton = {
            if (canSave) {
                SmallExtendedFloatingActionButton(
                    onClick = onSave,
                    icon = { Icon(Icons.Outlined.Check, contentDescription = null) },
                    text = { Text(stringResource(R.string.susfs_save)) },
                    expanded = true,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
    ) { innerPadding ->
        val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            header?.invoke()
            if (hint != null && !showList) {
                Text(
                    text = hint,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (showList) {
                // Search field
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    placeholder = { Text(stringResource(R.string.susfs_search_apps)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = null)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )

                // System apps toggle + Count
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = showSystem,
                            onClick = { showSystem = !showSystem },
                            label = { Text(stringResource(R.string.susfs_show_system_apps)) },
                            leadingIcon = if (showSystem) {
                                { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null
                        )
                        // Select all acts on the apps currently shown (search + system filter)
                        val visiblePackages = filteredApps.map { it.packageName }
                        val allVisibleSelected = visiblePackages.isNotEmpty() && selected.containsAll(visiblePackages)
                        FilterChip(
                            selected = allVisibleSelected,
                            enabled = visiblePackages.isNotEmpty(),
                            onClick = {
                                onSelectedChange(if (allVisibleSelected) selected - visiblePackages.toSet() else selected + visiblePackages)
                            },
                            label = {
                                Text(stringResource(if (allVisibleSelected) R.string.susfs_deselect_all else R.string.susfs_select_all))
                            },
                        )
                    }
                    Text(
                        text = stringResource(R.string.susfs_uid_filter_count, selected.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }

            if (loading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = navBarsBottom + 80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else if (showList && filteredApps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = navBarsBottom + 80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.susfs_no_rules),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (showList) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = navBarsBottom + 88.dp // Space for FAB
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hint != null) {
                        item(key = "hint") {
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(filteredApps, key = { it.packageName }) { app ->
                        val isSelected = app.packageName in selected
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val pkg = app.packageName
                                    onSelectedChange(if (isSelected) selected - pkg else selected + pkg)
                                },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) {
                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceBright
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppIconImage(
                                    packageInfo = app.packageInfo,
                                    label = app.label,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (app.installed) {
                                            "${app.packageName} · ${app.uid}"
                                        } else {
                                            "${app.packageName} · ${stringResource(R.string.susfs_app_not_installed)}"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { checked ->
                                        val pkg = app.packageName
                                        onSelectedChange(if (checked) selected + pkg else selected - pkg)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
