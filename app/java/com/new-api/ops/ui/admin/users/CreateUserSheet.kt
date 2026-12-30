package com.newapi.ops.ui.admin.users

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.SegmentedControl
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle

@Composable
internal fun CreateUserRole(roleIndex: Int, isCreating: Boolean, onRoleChange: (Int) -> Unit) {
    Column {
        FieldLabel("角色")
        SegmentedControl(
            options = listOf("普通用户", "管理员"),
            selectedIndex = roleIndex,
            onSelect = { if (!isCreating) onRoleChange(if (it == 1) 10 else 1) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (roleIndex == 1) {
            Text(
                text = "创建管理员账号需要额外进行安全验证",
                color = AppTheme.colors.ink3,
                style = FormHintStyle,
                modifier = Modifier.padding(start = 2.dp, top = 6.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreateUserSheet(
    canCreateAdmin: Boolean,
    state: CreateUserSheetState,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onDisplayNameChange: (String) -> Unit,
    onRoleChange: (Int) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isCreating = state.isSubmitting
    val roleIndex = if (canCreateAdmin && state.role >= 10) 1 else 0

    AppBottomSheet(
        onDismissRequest = onDismiss,
        dismissEnabled = !isCreating,
        title = "新建用户",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FormTextField(
                value = state.username,
                onValueChange = onUsernameChange,
                label = "用户名",
                placeholder = "用于登录的唯一标识",
                enabled = !isCreating,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            FormTextField(
                value = state.password,
                onValueChange = onPasswordChange,
                label = "密码",
                placeholder = "至少 8 位字符",
                enabled = !isCreating,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next,
                ),
            )
            FormTextField(
                value = state.displayName,
                onValueChange = onDisplayNameChange,
                label = "显示名称（可选）",
                placeholder = "留空则默认与用户名相同",
                enabled = !isCreating,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )

            if (canCreateAdmin) {
                CreateUserRole(roleIndex, isCreating, onRoleChange)
            }

            if (state.error != null) {
                Text(
                    text = state.error,
                    color = AppTheme.colors.crit,
                    style = FormHintStyle,
                )
            }

            Spacer(Modifier.height(4.dp))
            AppPrimaryButton(
                text = if (isCreating) "创建中…" else if (roleIndex == 1) "下一步：安全验证" else "创建用户",
                loading = isCreating,
                onClick = onSubmit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
