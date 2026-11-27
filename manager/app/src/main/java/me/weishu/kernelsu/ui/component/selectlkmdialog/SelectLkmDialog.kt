package me.weishu.kernelsu.ui.component.selectlkmdialog

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.weishu.kernelsu.R
import me.weishu.kernelsu.ui.component.material.SegmentedColumn
import me.weishu.kernelsu.ui.component.material.SegmentedRadioItem
import me.weishu.kernelsu.ui.screen.install.LkmVariant

internal val lkmDialogVariants = listOf(
    LkmVariant.XXKSU to R.string.install_lkm_xxksu,
    LkmVariant.KOWSU to R.string.install_lkm_kowsu,
    LkmVariant.NEXTKSU to R.string.install_lkm_nextksu,
    LkmVariant.OFFICIAL to R.string.install_lkm_official,
    LkmVariant.BAKASU to R.string.install_lkm_bakasu,
    LkmVariant.CUSTOM to R.string.install_upload_lkm_file
)

@Composable
fun SelectLkmDialog(
    show: Boolean,
    currentVariant: LkmVariant,
    onDismissRequest: () -> Unit,
    onSelectVariant: (LkmVariant) -> Unit
) {
    if (!show) return

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(R.string.install_select_lkm_variant)) },
        text = {
            SegmentedColumn(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                content = lkmDialogVariants.map { (variant, stringRes) ->
                    {
                        SegmentedRadioItem(
                            title = stringResource(stringRes),
                            selected = currentVariant == variant,
                            summaryContent = lkmSources[variant]?.let { source ->
                                {
                                    LkmSourceRow(
                                        source = source,
                                        primary = MaterialTheme.colorScheme.primary,
                                        secondary = LocalContentColor.current,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            },
                            onClick = { onSelectVariant(variant) }
                        )
                    }
                }
            )
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(android.R.string.ok))
            }
        }
    )
}
