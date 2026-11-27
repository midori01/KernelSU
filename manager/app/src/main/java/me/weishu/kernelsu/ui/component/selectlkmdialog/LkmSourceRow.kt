package me.weishu.kernelsu.ui.component.selectlkmdialog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun LkmSourceRow(source: LkmSource, primary: Color, secondary: Color, style: TextStyle) {
    val uriHandler = LocalUriHandler.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            text = source.shortSha,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(primary.copy(alpha = 0.12f))
                .clickable(interactionSource = null, indication = ripple(color = primary)) {
                    uriHandler.openUri(source.url)
                }
                .padding(horizontal = 6.dp, vertical = 2.dp),
            style = style.copy(color = primary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        )
        BasicText(
            text = source.date,
            style = style.copy(color = secondary, fontSize = 11.sp),
            softWrap = false,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
