package com.jetamp.syndicate_app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.jetamp.syndicate_app.util.Android12Utils
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object SyndicColors {
    val PureWhite = Color(0xFFFFFFFF)
    val PureBlack = Color(0xFF09090B)
    val Surface = Color(0xFF101D30)
    val SurfaceElevated = Color(0xFF1B2B40)
    val Border = Color.Transparent
    val BorderStrong = Color(0xFF9CB2C9)
    val InkMuted = Color(0xFF9CB2C9)
    val InkSubtle = Color(0xFF8197AE)

    /** Night glass palette shared by chat and the redesigned app surfaces. */
    val Canvas = Color(0xFF050B16)
    val Night = Color(0xFF071321)
    val Glass = Color(0xB51A2B42)
    val GlassStrong = Color(0xE6101D30)
    val GlassBorder = Color.Transparent
    val Ice = Color(0xFFDCEBFA)
    val MutedIce = Color(0xFF9CB2C9)
    val Accent = Color(0xFF1688F8)
    val Teal = Color(0xFF0AB5C4)

    // Semantic aliases mapped to white-base luxury monochrome
    val Obsidian = Night
    val Carbon = GlassStrong
    val Graphite = Glass
    val Alabaster = Ice
    val Silver = MutedIce
    val Ash = MutedIce
}

/** Geometri lembut (soft corner) yang dipakai seragam di seluruh app. */
object SyndicShapes {
    val Small = RoundedCornerShape(10.dp)
    val Field = RoundedCornerShape(14.dp)
    val Button = RoundedCornerShape(14.dp)
    val Card = RoundedCornerShape(16.dp)
    val Sheet = RoundedCornerShape(24.dp)
    val Pill = RoundedCornerShape(50)
    val Bubble = RoundedCornerShape(18.dp)
}

private val SyndicLightColorScheme = lightColorScheme(
    primary = SyndicColors.PureBlack,
    onPrimary = SyndicColors.PureWhite,
    secondary = SyndicColors.InkMuted,
    onSecondary = SyndicColors.PureWhite,
    background = SyndicColors.PureWhite,
    onBackground = SyndicColors.PureBlack,
    surface = SyndicColors.Surface,
    onSurface = SyndicColors.PureBlack,
    surfaceVariant = SyndicColors.SurfaceElevated,
    onSurfaceVariant = SyndicColors.InkMuted,
    outline = SyndicColors.Border
)

private val SoftShapes = Shapes(
    extraSmall = SyndicShapes.Small,
    small = SyndicShapes.Field,
    medium = SyndicShapes.Button,
    large = SyndicShapes.Card,
    extraLarge = SyndicShapes.Sheet
)

@Composable
fun SyndicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Android12Utils.isAndroid12OrHigher() -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> SyndicLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = SoftShapes,
        content = content
    )
}

/**
 * Permukaan kartu/panel dengan sudut lembut + shadow halus + latar putih.
 * Dipakai agar seluruh app punya karakter "premium" yang konsisten.
 */
fun Modifier.syndicSurface(
    shape: Shape = SyndicShapes.Card,
    background: Color = SyndicColors.PureWhite,
    elevation: Dp = 3.dp,
    borderColor: Color? = null
): Modifier = this
    .shadow(elevation = elevation, shape = shape, clip = false)
    .clip(shape)
    .background(background)
    .then(if (borderColor != null) Modifier.border(1.dp, borderColor, shape) else Modifier)

@Composable
fun SyndicDivider(modifier: Modifier = Modifier, color: Color = Color.Transparent) {
    HorizontalDivider(modifier = modifier, thickness = 1.dp, color = color)
}

@Composable
fun SyndicSectionHeader(title: String, trailing: String? = null, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(SyndicColors.GlassStrong)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title.uppercase(),
            color = SyndicColors.Ice,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.8.sp,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            Text(
                text = trailing.uppercase(),
                color = SyndicColors.MutedIce,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                letterSpacing = 1.sp
            )
        }
    }
    SyndicDivider()
}

@Composable
fun SyndicButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    inverted: Boolean = true,
    leadingIcon: ImageVector? = null
) {
    val container = if (inverted) SyndicColors.Accent else SyndicColors.Glass
    val content = Color.White
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = SyndicShapes.Button,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = SyndicColors.Glass,
            disabledContentColor = SyndicColors.MutedIce
        ),
        border = if (!inverted) BorderStroke(1.dp, SyndicColors.GlassBorder) else null,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        modifier = modifier
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text.uppercase(),
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            letterSpacing = 1.6.sp
        )
    }
}

@Composable
fun SyndicOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    borderColor: Color = SyndicColors.BorderStrong,
    leadingIcon: ImageVector? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = SyndicShapes.Button,
        border = BorderStroke(1.dp, if (enabled) SyndicColors.GlassBorder else SyndicColors.GlassBorder.copy(alpha = 0.45f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = SyndicColors.Glass,
            contentColor = SyndicColors.Ice,
            disabledContentColor = SyndicColors.MutedIce
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = modifier
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text.uppercase(),
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            letterSpacing = 1.4.sp
        )
    }
}

@Composable
fun SyndicTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    monospace: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    // Satu TextStyle dipakai ulang untuk teks input dan placeholder sehingga metrik
    // (fontSize + lineHeight) identik: tinggi field tidak berubah begitu user mengetik.
    val fieldTextStyle = TextStyle(
        color = SyndicColors.Ice,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif
    )
    Column(modifier = modifier.fillMaxWidth()) {
        if (label.isNotEmpty()) {
            Text(
                text = label.uppercase(),
                color = SyndicColors.MutedIce,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(SyndicColors.Glass, SyndicShapes.Field)
                .border(1.dp, SyndicColors.GlassBorder, SyndicShapes.Field)
                .padding(horizontal = 14.dp, vertical = 13.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                cursorBrush = SolidColor(SyndicColors.Ice),
                textStyle = fieldTextStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 20.dp),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            Text(
                                text = placeholder,
                                style = fieldTextStyle.copy(color = SyndicColors.MutedIce)
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }
    }
}

@Composable
fun SyndicMonogram(
    name: String,
    presence: String = "offline",
    size: Dp = 44.dp
) {
    val initials = name.trim()
        .split(" ")
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifEmpty { "SY" }

    val isOnline = presence.equals("online", ignoreCase = true)

    Box(
        modifier = Modifier
            .size(size)
            .background(
                if (isOnline) SyndicColors.PureBlack else SyndicColors.SurfaceElevated,
                CircleShape
            )
            .border(
                width = 1.dp,
                color = if (isOnline) SyndicColors.PureBlack else SyndicColors.BorderStrong,
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            color = if (isOnline) SyndicColors.PureWhite else SyndicColors.PureBlack,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            letterSpacing = 1.sp
        )
    }
}

@Composable
fun SyndicPresenceBadge(presence: String) {
    val norm = presence.lowercase()
    val displayText = when (norm) {
        "busy", "dnd" -> "BUSY (DND)"
        "away" -> "AWAY"
        "brb" -> "BE RIGHT BACK"
        "available" -> "AVAILABLE"
        "online" -> "ONLINE"
        else -> norm.uppercase()
    }
    val isBusy = norm == "busy" || norm == "dnd"
    val isAvailable = norm == "available" || norm == "online"

    Box(
        modifier = Modifier
            .background(
                color = when {
                    isBusy -> Color(0xFFDC2626)
                    isAvailable -> SyndicColors.PureBlack
                    else -> SyndicColors.PureWhite
                },
                shape = SyndicShapes.Pill
            )
            .border(
                1.dp,
                if (isAvailable || isBusy) SyndicColors.PureBlack else SyndicColors.BorderStrong,
                SyndicShapes.Pill
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = displayText,
            color = if (isAvailable || isBusy) SyndicColors.PureWhite else SyndicColors.InkMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )
    }
}

@Composable
fun SyndicPresenceDot(presence: String) {
    val norm = presence.lowercase()
    val isOnline = norm == "online" || norm == "available"
    val isBusy = norm == "busy" || norm == "dnd"

    Box(
        modifier = Modifier
            .size(10.dp)
            .background(
                color = when {
                    isBusy -> Color(0xFFDC2626)
                    isOnline -> Color(0xFF22C55E)
                    else -> Color(0xFFA1A1AA)
                },
                shape = CircleShape
            )
            .border(1.dp, SyndicColors.PureWhite, CircleShape)
    )
}
