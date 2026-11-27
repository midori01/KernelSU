package me.weishu.kernelsu.ui.screen.kernelmodule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.weishu.kernelsu.R
import me.weishu.kernelsu.data.model.KmodBlockStatus
import me.weishu.kernelsu.ui.component.material.ExpressiveDialog
import me.weishu.kernelsu.ui.component.material.SegmentedColumn
import me.weishu.kernelsu.ui.component.material.SegmentedListItem
import me.weishu.kernelsu.ui.component.material.TonalCard
import me.weishu.kernelsu.ui.component.statustag.StatusTagMaterial
import me.weishu.kernelsu.ui.util.KernelModule

@Composable
internal fun KmodStatusCardMaterial(
    status: KmodBlockStatus,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    val guardIconTint = if (status.guardAvailable) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.error
    }
    TonalCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = CardDefaults.shape,
        containerColor = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Security,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.kmod_status_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.kmod_status_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (status.saved.isNotEmpty()) {
                    StatusTagMaterial(
                        label = stringResource(R.string.kmod_saved_count, status.saved.size),
                        backgroundColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                if (status.isLkm) {
                    StatusTagMaterial(
                        label = stringResource(R.string.kmod_lkm),
                        backgroundColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
                if (status.logOk && status.guardAvailable) {
                    StatusTagMaterial(
                        label = stringResource(
                            if (status.guardArmed) {
                                R.string.kmod_guard_armed
                            } else {
                                R.string.kmod_guard_not_armed
                            }
                        ),
                        backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            if (loading && !status.available) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else if (!status.available) {
                StatusLine(
                    icon = Icons.Outlined.Warning,
                    title = stringResource(R.string.kmod_blocklist_unavailable),
                    summary = stringResource(R.string.kmod_status_refresh_error),
                    iconTint = MaterialTheme.colorScheme.error,
                    titleColor = MaterialTheme.colorScheme.error,
                )
            } else if (!status.logOk) {
                StatusLine(
                    icon = Icons.Outlined.Security,
                    title = stringResource(R.string.kmod_status_unknown),
                    summary = stringResource(R.string.kmod_status_unknown_body),
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                StatusLine(
                    icon = if (status.needsReboot) Icons.Outlined.Warning else Icons.Outlined.CheckCircle,
                    title = stringResource(
                        if (status.needsReboot) {
                            R.string.kmod_reboot_pending_title
                        } else {
                            R.string.kmod_reboot_clear_title
                        }
                    ),
                    summary = stringResource(
                        if (status.needsReboot) {
                            R.string.kmod_reboot_pending_body
                        } else {
                            R.string.kmod_reboot_clear_body
                        }
                    ),
                    iconTint = if (status.needsReboot) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    titleColor = if (status.needsReboot) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                StatusLine(
                    icon = if (status.guardAvailable) {
                        Icons.Outlined.CheckCircle
                    } else {
                        Icons.Outlined.Warning
                    },
                    title = stringResource(
                        if (status.guardAvailable) {
                            R.string.kmod_guard_available_title
                        } else {
                            R.string.kmod_guard_unavailable_title
                        }
                    ),
                    summary = stringResource(
                        if (status.guardAvailable) {
                            R.string.kmod_guard_available_body
                        } else {
                            R.string.kmod_guard_unavailable_body
                        }
                    ),
                    iconTint = guardIconTint,
                    titleColor = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun StatusLine(
    icon: ImageVector,
    title: String,
    summary: String,
    iconTint: Color,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp),
            tint = iconTint,
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = titleColor,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun KmodBlockedSectionMaterial(
    state: KmodBlockUiState,
    onAddClick: () -> Unit,
    onRemoveBlocked: (String) -> Unit,
    onRemoveAllRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SegmentedColumn(title = stringResource(R.string.kmod_blocked_title)) {
            if (state.blockedModules.isEmpty()) {
                item(key = "empty") {
                    SegmentedListItem(
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        headlineContent = { Text(stringResource(R.string.kmod_blocked_empty)) },
                    )
                }
            }
            state.blockedModules.forEach { name ->
                item(key = name) {
                    SegmentedListItem(
                        headlineContent = { Text(text = name, fontFamily = FontFamily.Monospace) },
                        supportingContent = if (state.requiresBootloopConfirmation(name)) {
                            {
                                Text(
                                    text = stringResource(R.string.kmod_will_bootloop),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        } else {
                            null
                        },
                        trailingContent = {
                            IconButton(
                                onClick = { onRemoveBlocked(name) },
                                enabled = !state.busy,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.kmod_remove),
                                )
                            }
                        },
                    )
                }
            }
            item(key = "add") {
                SegmentedListItem(
                    onClick = onAddClick,
                    enabled = state.hasLoadedStatus && !state.busy,
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.kmod_add_module)) },
                    supportingContent = { Text(stringResource(R.string.kmod_blocked_summary)) },
                )
            }
            if (state.blockedModules.size > 1) {
                item(key = "remove_all") {
                    SegmentedListItem(
                        onClick = onRemoveAllRequest,
                        enabled = !state.busy,
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.kmod_remove_all),
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                    )
                }
            }
        }
        if (state.busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun KmodAddDialogMaterial(
    state: KmodBlockUiState,
    onManualNameChange: (String) -> Unit,
    onAddManual: () -> Unit,
    onBlockRequest: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val canAdd = state.hasLoadedStatus && !state.busy && state.manualName.isNotBlank()
    ExpressiveDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.kmod_add_module)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.kmod_presets_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KmodBlockPresets.forEach { name ->
                        val blocked = name in state.blockedModules
                        val unsafe = state.requiresBootloopConfirmation(name)
                        FilterChip(
                            selected = blocked,
                            onClick = { onBlockRequest(name) },
                            enabled = state.hasLoadedStatus && !blocked && !state.busy,
                            label = { Text(name) },
                            leadingIcon = when {
                                blocked -> {
                                    { Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                }
                                unsafe -> {
                                    {
                                        Icon(
                                            imageVector = Icons.Outlined.Warning,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                                else -> null
                            },
                        )
                    }
                }
                OutlinedTextField(
                    value = state.manualName,
                    onValueChange = onManualNameChange,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state.hasLoadedStatus && !state.busy,
                    singleLine = true,
                    label = { Text(stringResource(R.string.kmod_manual_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canAdd) onAddManual() }),
                    supportingText = {
                        Text(
                            text = state.inputError?.let { stringResource(it.messageRes()) }
                                ?: stringResource(R.string.kmod_manual_help),
                        )
                    },
                    isError = state.inputError != null,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAddManual, enabled = canAdd) {
                Text(stringResource(R.string.kmod_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

@Composable
internal fun KmodLoadedModuleRowMaterial(
    module: KernelModule,
    blocked: Boolean,
    bootloopRisk: Boolean,
    blockEnabled: Boolean,
    busy: Boolean,
    onBlock: () -> Unit,
    onUnload: () -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val dependents = module.dependentNames()
    val menuItems = buildList {
        if (blockEnabled && !blocked && !busy) add(R.string.kmod_block_on_boot to onBlock)
        if (!busy) add(R.string.kmod_unload_action to onUnload)
        add(android.R.string.copy to onCopy)
    }
    SegmentedListItem(
        modifier = modifier,
        onClick = { menuExpanded = true },
        onLongClick = onCopy,
        headlineContent = {
            Text(
                text = module.name,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Column {
                Text(
                    text = stringResource(R.string.kmod_module_details, module.size, module.usedBy),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (dependents.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.kmod_dependents_warning, dependents.joinToString(", ")),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        trailingContent = {
            Box {
                when {
                    blocked -> StatusTagMaterial(
                        label = stringResource(R.string.kmod_already_blocked),
                        backgroundColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    bootloopRisk -> StatusTagMaterial(
                        label = stringResource(R.string.kmod_will_bootloop),
                        backgroundColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                DropdownMenuPopup(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
                        menuItems.forEachIndexed { index, (label, action) ->
                            SelectableDropdownMenuItem(
                                selected = false,
                                onClick = {
                                    menuExpanded = false
                                    action()
                                },
                                text = { Text(stringResource(label)) },
                                shapes = MenuDefaults.itemShape(index = index, count = menuItems.size),
                            )
                        }
                    }
                }
            }
        },
    )
}
