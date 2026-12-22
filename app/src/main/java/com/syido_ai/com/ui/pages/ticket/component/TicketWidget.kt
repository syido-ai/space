package com.syido_ai.com.ui.pages.ticket.component

import android.content.res.Configuration
import android.icu.text.Transliterator
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.syido_ai.com.R
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TicketInk = lightColorScheme().onSurface
private val TicketSerif = FontFamily(Font(R.font.ticket_serif_regular))
internal val LocalTicketSansSerif = compositionLocalOf<FontFamily?> { null }
internal val LocalTicketBaseWeight = compositionLocalOf { FontWeight.Normal }
private val TicketFontPadding = PlatformTextStyle(includeFontPadding = false)
private val TicketWidth = 300.dp
internal const val TicketAspectRatio = 300f / 180f
private val TicketHeight = TicketWidth / TicketAspectRatio
private val TicketTopPadding = 6.dp
private val TicketHeaderTopSpace = 8.dp
private val TicketStationGap = 8.dp

/** 卡包从站名行下方留白的末尾开始叠放下一张票 */
internal val LocalTicketPeek = compositionLocalOf<(Float) -> Unit> { {} }
private val TicketDateFormat = DateTimeFormatter.ofPattern("uuuu MM dd HH: mm", Locale.ROOT)
private val TicketTextRuns = Regex("""无座|[\x20-\x7E￥]+|(?:(?!无座)[^\x20-\x7E￥])+""")
// 保留原有的票面字形分段
private const val TicketSerifChars = "一上下中二他优余元其功务动包卧号商多它年座开式房无新票日月特硬站空等级能调车软选铺高￥"
private val TicketFontRuns = Regex("[A-Za-z]+|[$TicketSerifChars]+|[^A-Za-z$TicketSerifChars]+")
private const val StationTransliteratorId = "Han-Latin; Latin-ASCII"

// 在同一线程复用转写器，避免每张新票都重新加载ICU规则
private val StationTransliterator = ThreadLocal.withInitial {
    Transliterator.getInstance(StationTransliteratorId)
}

/** 显示纸质车票样式的行程信息，modifier用于指定票面布局尺寸 */
@Composable
fun TicketWidget(
    from: String,
    to: String,
    code: String,
    seat: String,
    type: String,
    price: Float,
    startTime: Long,
    endTime: Long,
    modifier: Modifier = Modifier,
    estimated: Boolean = false,
) {
    val fontResolver = ticketFontResolver()
    BoxWithConstraints(
        modifier = modifier.width(TicketWidth).aspectRatio(TicketAspectRatio),
        contentAlignment = Alignment.Center,
    ) {
        // 在布局和绘制阶段使用同一缩放倍率，由Compose对齐到实际像素
        val density = LocalDensity.current
        val scale = minOf(maxWidth / TicketWidth, maxHeight / TicketHeight)
        if (scale > 0f) {
            CompositionLocalProvider(
                LocalDensity provides Density(density.density * scale, density.fontScale),
                LocalFontFamilyResolver provides fontResolver,
            ) {
                TicketFace(from, to, code, seat, type, price, startTime)
            }
        }
    }
}

@Composable
private fun ticketFontResolver(): FontFamily.Resolver {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return LocalFontFamilyResolver.current
    }

    val context = LocalContext.current
    return remember(context) {
        // 清除票面的系统字重补偿，保留各字段指定的字重
        val configuration = Configuration().apply { fontWeightAdjustment = 0 }
        createFontFamilyResolver(context.createConfigurationContext(configuration))
    }
}

@Composable
private fun TicketFace(
    from: String,
    to: String,
    code: String,
    seat: String,
    type: String,
    price: Float,
    startTime: Long,
) {
    val round = RoundedCornerShape(4.dp)
    val (titleSize, textSize, pinyinSize, hintSize) = with(LocalDensity.current) {
        listOf(18.dp.toSp(), 12.dp.toSp(), 11.dp.toSp(), 9.dp.toSp())
    }
    val seatFSize = with(LocalDensity.current) { 10.dp.toSp() }
    val (year, month, day, time) = Instant.ofEpochMilli(startTime)
        .atZone(RailwayZone)
        .format(TicketDateFormat)
        .split(' ', limit = 4)

    Surface(
        modifier = Modifier.width(TicketWidth).height(TicketHeight),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFFD6E5F5),
        contentColor = TicketInk,
    ) {
        Column {
            Column(
                modifier = Modifier.weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = TicketTopPadding),
            ) {
                // 保留手工票面的油印区域
                // 暂时禁用
                // Box(Modifier.height(16.dp).width(80.dp).background(Color(0x74BB7676), round))

                val reportPeek = LocalTicketPeek.current
                val extra = with(LocalDensity.current) {
                    TicketTopPadding.roundToPx() + TicketHeaderTopSpace.roundToPx() +
                        TicketStationGap.roundToPx()
                }
                Spacer(Modifier.height(TicketHeaderTopSpace))
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .onSizeChanged { reportPeek((extra + it.height).toFloat()) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Station(from, titleSize, textSize, pinyinSize)
                    TrainCode(code, titleSize)
                    Station(to, titleSize, textSize, pinyinSize)
                }

                Spacer(Modifier.height(TicketStationGap))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                ) {
                    TicketLabel(year, textSize)
                    TicketLabel("年", hintSize)
                    TicketLabel(month, textSize)
                    TicketLabel("月", hintSize)
                    TicketLabel(day, textSize)
                    TicketLabel("日", hintSize)
                    TicketLabel(time, textSize)
                    TicketLabel("开", hintSize)

                    Spacer(Modifier.width(36.dp))
                    TicketTextRuns.findAll(seat).forEach { run ->
                        val text = run.value
                        if (text.first().code in 0x20..0x7E && text.endsWith('F')) {
                            // 将缩小后的F与座位数字垂直居中
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TicketLabel(text.dropLast(1), textSize)
                                TicketLabel("F", seatFSize)
                            }
                        } else {
                            val size = if (text == "无座" || text.first().code in 0x20..0x7E) textSize else hintSize
                            TicketLabel(text, size)
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                ) {
                    if (price >= 0f) {
                        TicketLabel("￥$price", textSize)
                        TicketLabel("元", hintSize)
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        modifier = Modifier.width(100.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        TicketLabel(type, textSize)
                    }
                }

                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(Modifier.weight(1f)) {
                        Box(
                            Modifier.width(120.dp).height(16.dp)
                                .background(Color(0x32000000), round),
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier.width(180.dp).height(16.dp)
                                .background(Color(0x32000000), round),
                        )
                    }
                    Box(Modifier.width(52.dp).height(52.dp).background(Color(0x32000000), RoundedCornerShape(8.dp)))
                }
            }

            Box(Modifier.height(24.dp).fillMaxWidth().background(Color(0xFFA1C9E7)))
        }
    }
}

@Composable
private fun Station(name: String, titleSize: TextUnit, textSize: TextUnit, pinyinSize: TextUnit) {
    val sansSerif = LocalTicketSansSerif.current
    val baseWeight = LocalTicketBaseWeight.current
    val stationSize = when(name.length) {
        4 -> with(LocalDensity.current) { (titleSize.toDp() - 2.dp).toSp() }
        5 -> with(LocalDensity.current) { (titleSize.toDp() - 5.dp).toSp() }
        else -> titleSize
    }
    val pinyin = remember(name) {
        // 使用Android自带的ICU转写，按票面样式连写音节
        val latin = runCatching {
            StationTransliterator.get()!!.transliterate(name)
        }.getOrDefault(name)
        latin.filterNot(Char::isWhitespace).replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.width(64.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                name.forEach { char ->
                    Text(
                        text = char.toString(),
                        color = TicketInk,
                        fontSize = stationSize,
                        fontFamily = sansSerif ?: FontFamily.Default,
                        fontWeight = baseWeight,
                        style = if (sansSerif == null) LocalTextStyle.current else ticketLabelStyle(),
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "站",
                modifier = Modifier.width(16.dp),
                fontFamily = FontFamily.Serif,
                fontSize = textSize,
                fontWeight = FontWeight.Bold,
                style = ticketLabelStyle(),
            )
        }
        Text(
            text = pinyin,
            modifier = Modifier.padding(end = 4.dp),
            fontFamily = TicketSerif,
            fontSize = pinyinSize,
            fontWeight = FontWeight.Normal,
            style = ticketLabelStyle(),
            maxLines = 1
        )
    }
}

@Composable
private fun TrainCode(code: String, fontSize: TextUnit) {
    val ink = LocalContentColor.current
    Box(modifier = Modifier.widthIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Text(
            text = code,
            fontFamily = TicketSerif,
            fontSize = fontSize,
            fontWeight = FontWeight.Normal,
            style = ticketLabelStyle(),
            softWrap = false,
            modifier = Modifier.drawBehind {
                // 文本测量宽度就是箭杆长度，右端只画上半边箭头
                val stroke = 0.75.dp.toPx()
                val end = Offset(size.width - stroke / 2, size.height - stroke / 2)
                drawLine(ink, Offset(stroke / 2, end.y), end, stroke)
                drawLine(ink, end - Offset(5.dp.toPx(), 2.dp.toPx()), end, stroke)
            }.padding(bottom = 3.dp),
        )
    }
}

@Composable
private fun TicketLabel(text: String, fontSize: TextUnit) {
    val baseFont = LocalTicketSansSerif.current ?: FontFamily.Default
    val baseWeight = LocalTicketBaseWeight.current
    val styledText = remember(text, baseFont, baseWeight) {
        // 专用字形沿用票面字重，其余文字使用所选字体和字重
        buildAnnotatedString {
            TicketFontRuns.findAll(text).forEach { run ->
                val first = run.value.first()
                val font = when (first) {
                    in 'A'..'Z', in 'a'..'z' -> TicketSerif
                    in TicketSerifChars -> FontFamily.Serif
                    else -> baseFont
                }
                withStyle(
                    SpanStyle(
                        fontFamily = font,
                        fontWeight = when (font) {
                            TicketSerif -> FontWeight.Normal
                            FontFamily.Serif -> FontWeight.Bold
                            else -> baseWeight
                        },
                    ),
                ) {
                    append(run.value)
                }
            }
        }
    }
    Text(text = styledText, fontSize = fontSize, style = ticketLabelStyle())
}

@Composable
private fun ticketLabelStyle() = LocalTextStyle.current.copy(
    color = TicketInk,
    lineHeight = TextUnit.Unspecified,
    platformStyle = TicketFontPadding,
    fontSynthesis = FontSynthesis.Weight,
)

@Preview
@Composable
fun TicketWidgetPreview() {
    // 预览只使用模拟行程
    val start = LocalDateTime.of(2026, 10, 1, 10, 0).atZone(RailwayZone)
    TicketWidget(
        from = "广州南",
        to = "深圳北",
        code = "G1234",
        seat = "01车08A号",
        type = "二等座",
        price = 100f,
        startTime = start.toInstant().toEpochMilli(),
        endTime = 0,
    )
}
