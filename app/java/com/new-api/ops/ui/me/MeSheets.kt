package com.newapi.ops.ui.me

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.SubmitStateEffect
import com.newapi.ops.ui.theme.MonoTextStyle

@Composable
internal fun RedeemCodeSheet(
    code: String,
    submitState: SheetSubmitState,
    onChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isSubmitting = submitState.isSubmitting
    AppBottomSheet(
        onDismissRequest = onDismiss,
        dismissEnabled = !isSubmitting,
        title = "兑换码充值",
        subtitle = "输入管理员发放的兑换码，成功后立即到账",
    ) {
        SubmitStateEffect(submitState)
        FormTextField(
            value = code,
            onValueChange = onChange,
            placeholder = "粘贴兑换码",
            error = submitState.error,
            enabled = !isSubmitting,
            textStyle = MonoTextStyle,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        )
        Spacer(Modifier.height(14.dp))
        AppPrimaryButton(
            text = if (isSubmitting) "兑换中…" else "立即兑换",
            loading = isSubmitting,
            onClick = onSubmit,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun EditProfileSheet(
    username: String,
    displayName: String,
    submitState: SheetSubmitState,
    onChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isSaving = submitState.isSubmitting
    AppBottomSheet(
        onDismissRequest = onDismiss,
        dismissEnabled = !isSaving,
        title = "个人资料",
        subtitle = "@$username",
    ) {
        SubmitStateEffect(submitState)
        FormTextField(
            value = displayName,
            onValueChange = onChange,
            label = "显示名称",
            placeholder = "输入显示名称",
            error = submitState.error,
            enabled = !isSaving,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSave() }),
        )
        Spacer(Modifier.height(14.dp))
        AppPrimaryButton(
            text = if (isSaving) "保存中…" else "保存",
            loading = isSaving,
            onClick = onSave,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
