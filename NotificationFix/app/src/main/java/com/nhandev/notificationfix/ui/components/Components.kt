package com.nhandev.notificationfix.ui.components

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.nhandev.notificationfix.domain.model.AppInfo
import com.nhandev.notificationfix.domain.model.AppStatus
import com.nhandev.notificationfix.domain.model.ThemePreference
import com.nhandev.notificationfix.ui.theme.LocalAppColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lazy in-memory LRU icon cache (120 FPS smooth scrolling even across 400+ apps). */
private object AppIconCache {
    private val cache = LruCache<String, ImageBitmap>(180)

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun load(context: Context, key: String, drawable: Drawable?, sizePx: Int = 96): ImageBitmap? {
        cache.get(key)?.let { return it }
        val resolved = drawable ?: try {
            context.packageManager.getApplicationIcon(key)
        } catch (_: Exception) {
            null
        }
        val bmp = try {
            resolved?.toBitmap(width = sizePx, height = sizePx)?.asImageBitmap()
        } catch (_: Exception) {
            null
        } ?: return null
        cache.put(key, bmp)
        return bmp
    }
}

@Composable
fun AppIconImage(
    packageName: String,
    drawable: Drawable?,
    size: Dp = 42.dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    var bitmap by remember(packageName) { mutableStateOf(AppIconCache.get(packageName)) }

    LaunchedEffect(packageName, drawable) {
        if (bitmap == null) {
            bitmap = withContext(Dispatchers.IO) {
                AppIconCache.load(context, packageName, drawable)
            }
        }
    }
    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = packageName,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp)),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.primarySoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Android,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(size * 0.56f),
            )
        }
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    containerColor: Color = LocalAppColors.current.card,
    borderColor: Color = LocalAppColors.current.border,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    tint: Color,
    background: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100.dp))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(tint)
            )
        }
        Text(
            text = text,
            color = tint,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ThemeCycleButton(
    current: ThemePreference,
    onSelect: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val next = when (current) {
        ThemePreference.SYSTEM -> ThemePreference.LIGHT
        ThemePreference.LIGHT -> ThemePreference.DARK
        ThemePreference.DARK -> ThemePreference.SYSTEM
    }
    val icon = when (current) {
        ThemePreference.LIGHT -> Icons.Rounded.LightMode
        ThemePreference.DARK -> Icons.Rounded.DarkMode
        ThemePreference.SYSTEM -> Icons.Rounded.BrightnessAuto
    }
    IconButton(
        onClick = { onSelect(next) },
        modifier = modifier
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.cardSubtle),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = "Đổi giao diện (${current.label})",
            tint = colors.textPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun AppItemCard(
    app: AppInfo,
    status: AppStatus?,
    isSelected: Boolean,
    isToggling: Boolean,
    onToggleSelect: () -> Unit,
    onToggleFix: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val isFixed = status?.isFullyFixed == true
    val fixedCount = status?.fixedCount ?: 0
    val totalCount = status?.totalCount ?: 5
    var expanded by remember(app.packageName) { mutableStateOf(false) }

    val borderColor = when {
        isSelected -> colors.primary
        isFixed -> colors.ok.copy(alpha = 0.35f)
        else -> colors.border
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onToggleSelect() },
        shape = RoundedCornerShape(18.dp),
        color = if (isSelected) colors.primarySoft.copy(alpha = 0.55f) else colors.card,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    AppIconImage(packageName = app.packageName, drawable = app.icon, size = 44.dp)
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(colors.primary)
                                .border(1.5.dp, colors.card, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 11.5.sp,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusPill(
                            text = if (isFixed) "Đã bảo vệ ($fixedCount/$totalCount)"
                            else "Chưa đủ ($fixedCount/$totalCount)",
                            tint = if (isFixed) colors.ok else colors.warn,
                            background = if (isFixed) colors.okSoft else colors.warnSoft,
                        )
                        Text(
                            text = if (expanded) "Ẩn" else "Chi tiết",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { expanded = !expanded }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                if (isToggling) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.4.dp,
                        color = colors.primary,
                    )
                } else {
                    Switch(
                        checked = isFixed,
                        onCheckedChange = { onToggleFix() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.ok,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.cardSubtle,
                            uncheckedBorderColor = colors.border,
                        ),
                    )
                }
            }

            AnimatedVisibility(visible = expanded && status != null) {
                if (status != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.cardSubtle)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (status.isXiaomiDevice) {
                            LayerBadgeRow("Miễn trừ MILLET / Greezer", status.milletProtected)
                            LayerBadgeRow("Tự khởi chạy HyperOS (10008)", status.autoStartAllowed)
                        } else {
                            LayerBadgeRow("Ưu tiên Standby (Exempted/Active)", status.standbyActive)
                            LayerBadgeRow("Mạng nền TCP (Netpolicy)", status.netpolicyWhitelisted)
                        }
                        LayerBadgeRow("Bỏ qua tối ưu pin (Doze)", status.dozeWhitelisted)
                        LayerBadgeRow("Chạy ngầm không giới hạn", status.runInBackgroundAllowed)
                        LayerBadgeRow("Giữ WakeLock đánh thức", status.wakeLockAllowed)
                    }
                }
            }
        }
    }
}

@Composable
private fun LayerBadgeRow(label: String, enabled: Boolean) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = colors.textSecondary,
        )
        Icon(
            imageVector = if (enabled) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (enabled) colors.ok else colors.textMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}
