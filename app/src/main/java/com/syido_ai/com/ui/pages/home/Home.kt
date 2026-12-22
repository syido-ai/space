package com.syido_ai.com.ui.pages.home

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.syido_ai.com.R
import com.syido_ai.com.ui.component.Page
import com.syido_ai.com.ui.component.ListField
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.theme.Spacing

@Composable
internal fun Home(onTicket: () -> Unit) {
    Page(stringResource(R.string.app_name)) {
        // 使用统一的设置分组样式
        ListField(Modifier.padding(Spacing.Default)) {
            TitledListItem(
                title = stringResource(R.string.ticket),
                leadingContent = { Symbol("\ue8b0") },
                trailingContent = { Symbol("\ue5cc") },
                onClick = onTicket,
            )
        }
    }
}
