package com.syido_ai.com.ui.component

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/** 统一项目输入框的圆角、色调、空值提示和焦点描边 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AppTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String = label,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    isError: Boolean = false,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    suffix: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = TextFieldDefaults.roundedShape
    val scheme = MaterialTheme.colorScheme
    // 空字段显示占位提示，有值时才显示标签
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = if (focused && enabled) {
            modifier.border(1.dp, if (isError) scheme.error else scheme.primary, shape)
        } else modifier,
        label = if (value.isNotEmpty()) ({ Text(label) }) else null,
        placeholder = if (value.isEmpty()) ({ Text(hint) }) else null,
        shape = shape,
        colors = TextFieldDefaults.tonalColors(),
        interactionSource = interaction,
        enabled = enabled,
        readOnly = readOnly,
        isError = isError,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        suffix = suffix,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        singleLine = true,
    )
}
