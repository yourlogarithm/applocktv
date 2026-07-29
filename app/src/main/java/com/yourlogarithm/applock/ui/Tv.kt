package com.yourlogarithm.applock.ui

import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap

private val Accent = Color(0xFF4C8DFF)
private val Background = Color(0xFF0A0A0F)
private val Surface = Color(0xFF1C1C22)
private val SurfaceFocused = Color(0xFF2B2B36)

@Composable
fun AppLockTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            background = Background,
            surface = Surface,
            onBackground = Color(0xFFF2F2F7),
            onSurface = Color(0xFFF2F2F7),
        ),
        content = content,
    )
}

@Composable
fun ScreenTitle(text: String, subtitle: String? = null) {
    Column(modifier = Modifier.padding(bottom = 20.dp)) {
        Text(text, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) {
            Text(
                subtitle,
                fontSize = 16.sp,
                color = Color(0xFFA0A0B0),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text.uppercase(),
        fontSize = 13.sp,
        letterSpacing = 1.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = Accent,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

/**
 * A focusable row. `clickable` is what makes it reachable with the D-pad and activatable with the
 * centre button; the focus highlight has to be explicit because there is no pointer on a TV.
 */
@Composable
fun TvRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) SurfaceFocused else Surface)
            .border(
                BorderStroke(2.dp, if (focused) Accent else Color.Transparent),
                RoundedCornerShape(12.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.5f)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(subtitle, fontSize = 14.sp, color = Color(0xFFA0A0B0))
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(14.dp))
            trailing()
        }
    }
}

/** Checkbox-ish indicator; drawn as text so no extra icon dependency is needed at runtime. */
@Composable
fun StateBadge(checked: Boolean, checkedLabel: String = "ON", uncheckedLabel: String = "OFF") {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (checked) Accent else Color(0xFF3A3A46))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            if (checked) checkedLabel else uncheckedLabel,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (checked) Color(0xFF0A0A0F) else Color(0xFFC0C0CC),
        )
    }
}

@Composable
fun AppIcon(icon: Drawable?, size: Int = 40) {
    val bitmap = remember(icon) {
        runCatching { icon?.toBitmap(size * 2, size * 2)?.asImageBitmap() }.getOrNull()
    }
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(size.dp))
    } else {
        Box(
            Modifier
                .size(size.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF3A3A46)),
        )
    }
}
