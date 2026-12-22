package com.syido_ai.com.ui.pages.ticket

import android.app.Application
import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.FontFamily as AndroidFontFamily
import android.graphics.fonts.FontStyle
import android.graphics.fonts.SystemFonts
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SimplifiedChineseIndex = 2

/** 保存票面字重与系统内置非衬线字体的使用偏好 */
internal class TicketFont(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("ticket_style", Context.MODE_PRIVATE)
    private var noto by mutableStateOf<Typeface?>(null)
    // 沿用原开关键值，让已启用字体替换的用户直接切到内置字体
    var enabled by mutableStateOf(preferences.getBoolean("hei", false))
        private set
    var bold by mutableStateOf(preferences.getBoolean("bold", false))
        private set
    val active by derivedStateOf {
        if (enabled) {
            noto?.let { FontFamily(Typeface.create(it, if (bold) Typeface.BOLD else Typeface.NORMAL)) }
                ?: FontFamily.SansSerif
        } else {
            null
        }
    }

    init {
        viewModelScope.launch {
            noto = withContext(Dispatchers.IO) { findSystemNoto() }
        }
    }

    /** 设置票面是否使用内置非衬线字体 */
    fun enable(value: Boolean) {
        enabled = value
        preferences.edit().putBoolean("hei", value).apply()
    }

    /** 保存票面的独立加粗开关 */
    fun updateBold(value: Boolean) {
        bold = value
        preferences.edit().putBoolean("bold", value).apply()
    }
}

private fun findSystemNoto(): Typeface? = runCatching {
    // 从Android字体列表挑选简体中文字形和字重，缺失时由调用方使用sans-serif
    val fonts = SystemFonts.getAvailableFonts().filter {
        val name = it.file?.name.orEmpty()
        val simplified = name.startsWith("NotoSansSC") || name.startsWith("NotoSansCJKsc", ignoreCase = true)
        val collection = name.startsWith("NotoSansCJK") && it.ttcIndex == SimplifiedChineseIndex
        (simplified || collection) && it.style.slant == FontStyle.FONT_SLANT_UPRIGHT
    }.distinctBy { it.style.weight }

    val first = fonts.firstOrNull() ?: return null
    val family = AndroidFontFamily.Builder(first)
    fonts.drop(1).forEach { family.addFont(it) }
    Typeface.CustomFallbackBuilder(family.build())
        .setSystemFallback("sans-serif")
        .build()
}.getOrNull()
