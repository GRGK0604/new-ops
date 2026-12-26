package com.newapi.ops.ui.me

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.SubmitStateEffect
import com.newapi.ops.ui.theme.MonoTextStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RedeemCodeSheet(
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var key by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val isSubmitting = submitState.isSubmitting
    val displayError = localError ?: submitState.error

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "兑换码充值",
        subtitle = "输入管理员发放的兑换码，成功后立即到账",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        FormTextField(
            value = key,
            onValueChange = {
                key = it
                localError = null
                onClearServerError()
            },
            placeholder = "粘贴兑换码",
            error = displayError,
            enabled = !isSubmitting,
            textStyle = MonoTextStyle,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (key.trim().isEmpty()) {
                        localError = "请输入兑换码"
                    } else {
                        onSubmit(key)
                    }
                },
            ),
        )
        Spacer(Modifier.height(14.dp))
        AppPrimaryButton(
            text = if (isSubmitting) "兑换中…" else "立即兑换",
            loading = isSubmitting,
            onClick = {
                if (key.trim().isEmpty()) {
                    localError = "请输入兑换码"
                } else {
                    onSubmit(key)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditProfileSheet(
    username: String,
    initialDisplayName: String,
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var displayName by remember { mutableStateOf(initialDisplayName) }
    var localError by remember { mutableStateOf<String?>(null) }
    val isSaving = submitState.isSubmitting
    val displayError = localError ?: submitState.error

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "个人资料",
        subtitle = "@$username",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        FormTextField(
            value = displayName,
            onValueChange = {
                displayName = it
                localError = null
                onClearServerError()
            },
            label = "显示名称",
            placeholder = "输入显示名称",
            error = displayError,
            enabled = !isSaving,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (displayName.trim().isEmpty()) {
                        localError = "显示名称不能为空"
                    } else {
                        onSave(displayName)
                    }
                },
            ),
        )
        Spacer(Modifier.height(14.dp))
        AppPrimaryButton(
            text = if (isSaving) "保存中…" else "保存",
            loading = isSaving,
            onClick = {
                if (displayName.trim().isEmpty()) {
                    localError = "显示名称不能为空"
                } else {
                    onSave(displayName)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
