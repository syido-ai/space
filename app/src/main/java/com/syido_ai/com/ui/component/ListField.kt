package com.syido_ai.com.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItem as MaterialListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import com.syido_ai.com.ui.theme.Spacing

/** 分组统一处理外侧圆角和条目间距 */
@Composable
fun ListField(
    modifier: Modifier = Modifier,
    label: String? = null,
    content: @Composable ListFieldScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        if (label != null) {
            Text(
                text = label,
                modifier = Modifier.padding(start = Spacing.Small, bottom = Spacing.Small),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large),
            verticalArrangement = Arrangement.spacedBy(Spacing.ExtraTiny),
        ) {
            ListFieldScope.content()
        }
    }
}

/** 在ListField中混排自定义条目和标准标题条目 */
object ListFieldScope {
    /** 包装任意Compose内容，未指定点击事件时由内部控件处理交互 */
    @Composable
    fun ListItem(
        modifier: Modifier = Modifier,
        onClick: (() -> Unit)? = null,
        content: @Composable () -> Unit,
    ) {
        // 将点击反馈限制在条目的圆角内
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            val click = if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)
            Box(Modifier.fillMaxWidth().then(click)) { content() }
        }
    }

    /** 使用Material标题布局，前置自定义内容优先于图标 */
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    fun TitledListItem(
        title: String,
        subtitle: String? = null,
        icon: ImageVector? = null,
        modifier: Modifier = Modifier,
        leadingContent: (@Composable () -> Unit)? = null,
        trailingContent: (@Composable () -> Unit)? = null,
        verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
        onClick: () -> Unit = {},
    ) {
        // 标准条目沿用Material的点击反馈，外层只提供分组外观
        ListItem(modifier = modifier) {
            MaterialListItem(
                onClick = onClick,
                verticalAlignment = verticalAlignment,
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                supportingContent = subtitle?.let { { Text(it) } },
                leadingContent = leadingContent ?: icon?.let { { Icon(it, null) } },
                trailingContent = trailingContent,
            ) {
                Text(title)
            }
        }
    }
}

@Preview
@Composable
private fun ListFieldPreview() {
    // 同一分组内可以直接插入自定义布局
    ListField(Modifier.padding(Spacing.Default), "标签") {
        TitledListItem("标题", "副标题")
        ListItem {
            Text("自定义内容", Modifier.padding(Spacing.Default))
        }
    }
}
