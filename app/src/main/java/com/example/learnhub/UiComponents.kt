package com.example.learnhub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.learnhub.ui.theme.*

@Composable
fun RoshaniBrandLogo(
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    showBadgeSurface: Boolean = true
) {
    if (showBadgeSurface) {
        Surface(
            modifier = modifier.size(size),
            shape = CircleShape,
            color = WarmIvory,
            border = BorderStroke(1.5.dp, TerracottaSoft.copy(alpha = 0.65f)),
            shadowElevation = 4.dp
        ) {
            Image(
                painter = painterResource(id = R.drawable.roshani_logo),
                contentDescription = "Roshani Technologies Logo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(size * 0.14f)
            )
        }
    } else {
        Image(
            painter = painterResource(id = R.drawable.roshani_logo),
            contentDescription = "Roshani Technologies Logo",
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size)
        )
    }
}

@Composable
fun GraduationCapIllustration(
    modifier: Modifier = Modifier,
    color: Color = IceSky,
    accentColor: Color = RoyalNavy
) {
    val currentColor by rememberUpdatedState(color)
    val currentAccentColor by rememberUpdatedState(accentColor)

    Spacer(
        modifier = modifier
            .size(112.dp)
            .drawWithCache {
                val w = size.width
                val h = size.height

                val haloCenter = Offset(w * 0.5f, h * 0.5f)
                val haloRadius = w * 0.46f

                val boardPath = Path().apply {
                    moveTo(w * 0.5f, h * 0.16f)
                    lineTo(w * 0.92f, h * 0.36f)
                    lineTo(w * 0.5f, h * 0.56f)
                    lineTo(w * 0.08f, h * 0.36f)
                    close()
                }

                val capBodyPath = Path().apply {
                    moveTo(w * 0.25f, h * 0.46f)
                    lineTo(w * 0.5f, h * 0.58f)
                    lineTo(w * 0.75f, h * 0.46f)
                    lineTo(w * 0.75f, h * 0.70f)
                    quadraticTo(w * 0.5f, h * 0.84f, w * 0.25f, h * 0.70f)
                    close()
                }

                val tasselStart = Offset(w * 0.84f, h * 0.39f)
                val tasselEnd = Offset(w * 0.84f, h * 0.68f)
                val tasselStroke = w * 0.035f
                val tasselDotCenter = Offset(w * 0.84f, h * 0.71f)
                val tasselDotRadius = w * 0.048f

                onDrawBehind {
                    drawCircle(
                        color = currentColor.copy(alpha = 0.25f),
                        radius = haloRadius,
                        center = haloCenter
                    )
                    drawPath(path = boardPath, color = currentColor)
                    drawPath(path = capBodyPath, color = currentAccentColor)
                    drawLine(
                        color = SteelBlue,
                        start = tasselStart,
                        end = tasselEnd,
                        strokeWidth = tasselStroke,
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = MistBlue,
                        radius = tasselDotRadius,
                        center = tasselDotCenter
                    )
                }
            }
    )
}

@Composable
fun SubjectImagePlaceholder(
    modifier: Modifier = Modifier,
    backgroundColor: Color = SurfaceTint,
    iconTint: Color = TerracottaDeep
) {
    val currentTint by rememberUpdatedState(iconTint)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(backgroundColor)
            .drawWithCache {
                val w = 30.dp.toPx()
                val h = w
                val cx = size.width / 2f
                val cy = size.height / 2f
                val left = cx - w / 2f
                val top = cy - h / 2f

                val outerStroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
                val innerStroke = Stroke(width = w * 0.065f, cap = StrokeCap.Round)

                val cubeOutline = Path().apply {
                    moveTo(cx, top + h * 0.14f)
                    lineTo(left + w * 0.84f, top + h * 0.33f)
                    lineTo(left + w * 0.84f, top + h * 0.69f)
                    lineTo(cx, top + h * 0.88f)
                    lineTo(left + w * 0.16f, top + h * 0.69f)
                    lineTo(left + w * 0.16f, top + h * 0.33f)
                    close()
                }
                val ribTopLeft = Offset(left + w * 0.16f, top + h * 0.33f)
                val ribTopRight = Offset(left + w * 0.84f, top + h * 0.33f)
                val ribCenter = Offset(cx, top + h * 0.51f)
                val ribBottom = Offset(cx, top + h * 0.88f)
                val ringRadius = w * 0.44f

                onDrawBehind {
                    val tint = currentTint
                    drawCircle(
                        color = tint.copy(alpha = 0.22f),
                        radius = ringRadius,
                        center = Offset(cx, cy),
                        style = innerStroke
                    )
                    drawPath(cubeOutline, color = tint, style = outerStroke)
                    drawLine(tint, ribTopLeft, ribCenter, strokeWidth = w * 0.065f, cap = StrokeCap.Round)
                    drawLine(tint, ribTopRight, ribCenter, strokeWidth = w * 0.065f, cap = StrokeCap.Round)
                    drawLine(tint, ribCenter, ribBottom, strokeWidth = w * 0.065f, cap = StrokeCap.Round)
                }
            }
    )
}

@Composable
fun CheckBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(RoyalNavy)
            .semantics { contentDescription = "Enrolled" }
            .drawWithCache {
                val w = 12.dp.toPx()
                val h = w
                val left = (size.width - w) / 2f
                val top = (size.height - h) / 2f
                val path = Path().apply {
                    moveTo(left + w * 0.15f, top + h * 0.52f)
                    lineTo(left + w * 0.42f, top + h * 0.78f)
                    lineTo(left + w * 0.85f, top + h * 0.24f)
                }
                val stroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                onDrawBehind {
                    drawPath(
                        path = path,
                        color = PureWhite,
                        style = stroke
                    )
                }
            }
    )
}

@Composable
fun ScoreRingBadge(
    percentage: Float,
    pillText: String,
    modifier: Modifier = Modifier
) {
    val clamped by rememberUpdatedState((percentage / 100f).coerceIn(0f, 1f))
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(156.dp),
            contentAlignment = Alignment.Center
        ) {
            Spacer(
                modifier = Modifier
                    .size(136.dp)
                    .drawWithCache {
                        val ringStroke = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                        val activeBrush = Brush.sweepGradient(
                            colors = listOf(ForestGreen, TerracottaDeep, Terracotta, ForestGreen)
                        )
                        onDrawBehind {
                            drawArc(
                                color = ForestSoft,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = ringStroke
                            )
                            drawArc(
                                brush = activeBrush,
                                startAngle = -90f,
                                sweepAngle = 360f * clamped,
                                useCenter = false,
                                style = ringStroke
                            )
                        }
                    }
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "MY SCORE",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${percentage.toInt()}%",
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    color = NavyAbyss
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(RoyalNavy)
                    .drawWithCache {
                        val w = 14.dp.toPx()
                        val h = w
                        val left = (size.width - w) / 2f
                        val top = (size.height - h) / 2f
                        val strokeWidth = 1.8.dp.toPx()
                        val circleStroke = Stroke(width = strokeWidth)
                        val circleCenter = Offset(left + w * 0.5f, top + h * 0.36f)
                        val circleRadius = w * 0.28f
                        val leftStart = Offset(left + w * 0.38f, top + h * 0.62f)
                        val leftEnd = Offset(left + w * 0.28f, top + h * 0.92f)
                        val rightStart = Offset(left + w * 0.62f, top + h * 0.62f)
                        val rightEnd = Offset(left + w * 0.72f, top + h * 0.92f)
                        onDrawBehind {
                            drawCircle(
                                color = IceSky,
                                radius = circleRadius,
                                center = circleCenter,
                                style = circleStroke
                            )
                            drawLine(
                                color = IceSky,
                                start = leftStart,
                                end = leftEnd,
                                strokeWidth = strokeWidth,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = IceSky,
                                start = rightStart,
                                end = rightEnd,
                                strokeWidth = strokeWidth,
                                cap = StrokeCap.Round
                            )
                        }
                    }
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Surface(
            color = RoyalNavy,
            shape = RoundedCornerShape(50)
        ) {
            Text(
                text = pillText,
                color = IceSky,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
fun RolePillBadge(
    role: String,
    modifier: Modifier = Modifier
) {
    val containerColor = when (role) {
        "Admin" -> ForestDeep
        "Instructor", "Faculty" -> TerracottaDeep
        else -> ForestSoft
    }
    val contentColor = when (role) {
        "Admin" -> WarmIvory
        "Instructor", "Faculty" -> WarmIvory
        else -> ForestDeep
    }

    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(50)
    ) {
        Text(
            text = role,
            color = contentColor,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}

@Composable
fun LearnHubTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            Surface(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack),
                color = IceSky.copy(alpha = 0.55f),
                shape = CircleShape,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    BackArrowIcon(tint = RoyalNavy)
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = NavyAbyss,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (trailingContent != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingContent()
        }
    }
}

@Composable
fun LearnHubSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, OutlineBorder)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    text = placeholder,
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            trailingIcon = {
                SearchIcon(tint = SteelBlue)
            },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = PureWhite,
                unfocusedContainerColor = PureWhite,
                focusedTextColor = NavyAbyss,
                unfocusedTextColor = NavyAbyss
            )
        )
    }
}

@Composable
fun learnHubTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = RoyalNavy,
    unfocusedBorderColor = OutlineBorder,
    focusedLabelColor = RoyalNavy,
    unfocusedLabelColor = TextSecondary,
    cursorColor = RoyalNavy,
    focusedContainerColor = PureWhite,
    unfocusedContainerColor = PureWhite,
    focusedTextColor = NavyAbyss,
    unfocusedTextColor = NavyAbyss
)

@Composable
fun BackArrowIcon(
    tint: Color = NavyAbyss,
    size: Dp = 18.dp
) {
    val currentTint by rememberUpdatedState(tint)
    Spacer(
        modifier = Modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val stroke = 2.dp.toPx()
                val p1s = Offset(w * 0.8f, h * 0.5f)
                val p1e = Offset(w * 0.2f, h * 0.5f)
                val p2s = Offset(w * 0.45f, h * 0.24f)
                val p3s = Offset(w * 0.45f, h * 0.76f)
                onDrawBehind {
                    val c = currentTint
                    drawLine(c, p1s, p1e, strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(c, p2s, p1e, strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(c, p3s, p1e, strokeWidth = stroke, cap = StrokeCap.Round)
                }
            }
    )
}

@Composable
fun SearchIcon(
    tint: Color = SteelBlue,
    size: Dp = 20.dp
) {
    val currentTint by rememberUpdatedState(tint)
    Spacer(
        modifier = Modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val strokeWidth = 2.dp.toPx()
                val circleStroke = Stroke(width = strokeWidth)
                val circleRadius = w * 0.30f
                val circleCenter = Offset(w * 0.42f, h * 0.42f)
                val handleStart = Offset(w * 0.64f, h * 0.64f)
                val handleEnd = Offset(w * 0.86f, h * 0.86f)
                onDrawBehind {
                    val c = currentTint
                    drawCircle(c, radius = circleRadius, center = circleCenter, style = circleStroke)
                    drawLine(c, handleStart, handleEnd, strokeWidth = strokeWidth, cap = StrokeCap.Round)
                }
            }
    )
}

@Composable
fun EmailIcon(
    tint: Color = SteelBlue,
    size: Dp = 20.dp
) {
    val currentTint by rememberUpdatedState(tint)
    Spacer(
        modifier = Modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val strokeWidth = 1.8.dp.toPx()
                val rectStroke = Stroke(width = strokeWidth)
                val flapStroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                val topLeft = Offset(w * 0.1f, h * 0.22f)
                val rectSize = Size(w * 0.8f, h * 0.56f)
                val radius = CornerRadius(w * 0.1f, w * 0.1f)
                val flap = Path().apply {
                    moveTo(w * 0.14f, h * 0.28f)
                    lineTo(w * 0.5f, h * 0.55f)
                    lineTo(w * 0.86f, h * 0.28f)
                }
                onDrawBehind {
                    val c = currentTint
                    drawRoundRect(c, topLeft = topLeft, size = rectSize, cornerRadius = radius, style = rectStroke)
                    drawPath(flap, color = c, style = flapStroke)
                }
            }
    )
}

@Composable
fun LockIcon(
    tint: Color = SteelBlue,
    size: Dp = 20.dp
) {
    val currentTint by rememberUpdatedState(tint)
    Spacer(
        modifier = Modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val strokeWidth = 1.8.dp.toPx()
                val arcStroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                val rectStroke = Stroke(width = strokeWidth)
                val arcTopLeft = Offset(w * 0.28f, h * 0.12f)
                val arcSize = Size(w * 0.44f, h * 0.42f)
                val bodyTopLeft = Offset(w * 0.18f, h * 0.42f)
                val bodySize = Size(w * 0.64f, h * 0.46f)
                val bodyRadius = CornerRadius(w * 0.1f, w * 0.1f)
                val keyholeCenter = Offset(w * 0.5f, h * 0.65f)
                val keyholeRadius = w * 0.06f
                onDrawBehind {
                    val c = currentTint
                    drawArc(
                        color = c,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = arcStroke
                    )
                    drawRoundRect(c, topLeft = bodyTopLeft, size = bodySize, cornerRadius = bodyRadius, style = rectStroke)
                    drawCircle(c, radius = keyholeRadius, center = keyholeCenter)
                }
            }
    )
}

@Composable
fun PersonIcon(
    tint: Color = SteelBlue,
    size: Dp = 20.dp
) {
    val currentTint by rememberUpdatedState(tint)
    Spacer(
        modifier = Modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val strokeWidth = 1.8.dp.toPx()
                val circleStroke = Stroke(width = strokeWidth)
                val arcStroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                val headCenter = Offset(w * 0.5f, h * 0.32f)
                val headRadius = w * 0.18f
                val bodyTopLeft = Offset(w * 0.18f, h * 0.56f)
                val bodySize = Size(w * 0.64f, h * 0.48f)
                onDrawBehind {
                    val c = currentTint
                    drawCircle(c, radius = headRadius, center = headCenter, style = circleStroke)
                    drawArc(
                        color = c,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = bodyTopLeft,
                        size = bodySize,
                        style = arcStroke
                    )
                }
            }
    )
}

@Composable
fun PlayCircleIcon(
    containerColor: Color = RoyalNavy,
    iconTint: Color = PureWhite,
    size: Dp = 40.dp
) {
    val currentTint by rememberUpdatedState(iconTint)
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor)
            .drawWithCache {
                val w = (size * 0.42f).toPx()
                val h = w
                val left = (this.size.width - w) / 2f
                val top = (this.size.height - h) / 2f
                val triangle = Path().apply {
                    moveTo(left + w * 0.25f, top + h * 0.15f)
                    lineTo(left + w * 0.85f, top + h * 0.5f)
                    lineTo(left + w * 0.25f, top + h * 0.85f)
                    close()
                }
                onDrawBehind {
                    drawPath(triangle, color = currentTint)
                }
            }
    )
}

@Composable
fun NavGlyph(
    index: Int,
    selected: Boolean
) {
    val tint by rememberUpdatedState(if (selected) RoyalNavy else TextSecondary)
    Spacer(
        modifier = Modifier
            .size(20.dp)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val strokeWidth = 1.8.dp.toPx()
                val stroke = Stroke(width = strokeWidth)
                val roundStroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                val house = if (index == 0) {
                    Path().apply {
                        moveTo(w * 0.14f, h * 0.48f)
                        lineTo(w * 0.5f, h * 0.16f)
                        lineTo(w * 0.86f, h * 0.48f)
                        lineTo(w * 0.86f, h * 0.86f)
                        lineTo(w * 0.14f, h * 0.86f)
                        close()
                    }
                } else null
                val gridSize = Size(w * 0.32f, h * 0.32f)
                val gridRadius = CornerRadius(w * 0.06f, w * 0.06f)
                val g1 = Offset(w * 0.12f, h * 0.12f)
                val g2 = Offset(w * 0.56f, h * 0.12f)
                val g3 = Offset(w * 0.12f, h * 0.56f)
                val g4 = Offset(w * 0.56f, h * 0.56f)
                val playRectTopLeft = Offset(w * 0.12f, h * 0.18f)
                val playRectSize = Size(w * 0.76f, h * 0.64f)
                val playRectRadius = CornerRadius(w * 0.14f, w * 0.14f)
                val play = if (index == 2) {
                    Path().apply {
                        moveTo(w * 0.42f, h * 0.34f)
                        lineTo(w * 0.68f, h * 0.5f)
                        lineTo(w * 0.42f, h * 0.66f)
                        close()
                    }
                } else null
                val headCenter = Offset(w * 0.5f, h * 0.32f)
                val headRadius = w * 0.17f
                val bodyTopLeft = Offset(w * 0.18f, h * 0.56f)
                val bodySize = Size(w * 0.64f, h * 0.48f)

                onDrawBehind {
                    val c = tint
                    when (index) {
                        0 -> drawPath(house!!, color = c, style = roundStroke)
                        1 -> {
                            drawRoundRect(c, g1, gridSize, gridRadius, style = stroke)
                            drawRoundRect(c, g2, gridSize, gridRadius, style = stroke)
                            drawRoundRect(c, g3, gridSize, gridRadius, style = stroke)
                            drawRoundRect(c, g4, gridSize, gridRadius, style = stroke)
                        }
                        2 -> {
                            drawRoundRect(c, playRectTopLeft, playRectSize, playRectRadius, style = stroke)
                            drawPath(play!!, color = c)
                        }
                        else -> {
                            drawCircle(c, radius = headRadius, center = headCenter, style = stroke)
                            drawArc(c, 180f, 180f, useCenter = false, topLeft = bodyTopLeft, size = bodySize, style = roundStroke)
                        }
                    }
                }
            }
    )
}
