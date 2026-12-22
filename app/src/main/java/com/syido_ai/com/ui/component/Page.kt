package com.syido_ai.com.ui.component

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.sp
import com.syido_ai.com.R
import com.syido_ai.com.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    extendBehindNavigationBar: Boolean = true,
    scrollable: Boolean = true,
    includeBottomSpacing: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = if (extendBehindNavigationBar) {
            ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        } else {
            ScaffoldDefaults.contentWindowInsets
        },
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Symbol("\ue5c4", stringResource(R.string.back))
                        }
                    }
                }
            )
        }
    ) { padding ->
        val scroll = if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).then(scroll)) {
            // 滚动页面把留白放进内容，避免在视口底部形成固定空带
            val body = if (scrollable) Modifier else Modifier.weight(1f, fill = false)
            Box(body.fillMaxWidth(), content = content)
            if (includeBottomSpacing) VerticalSpacer(Spacing.Default)
            if (scrollable && extendBehindNavigationBar) {
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

private val symbols = FontFamily(Font(R.font.material_symbols_rounded, FontWeight.Normal))

@Composable
internal fun Symbol(glyph: String, description: String? = null) {
    Text(
        text = glyph,
        fontFamily = symbols,
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 24.sp,
        modifier = Modifier.clearAndSetSemantics {
            if (description != null) contentDescription = description
        }
    )
}
