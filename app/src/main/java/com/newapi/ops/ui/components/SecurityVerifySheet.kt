package com.newapi.ops.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.common.SecurityVerifyMethod
import com.newapi.ops.ui.common.SecurityVerifyState
import com.newapi.ops.ui.theme.AppTheme

/**
 * 安全验证弹层，纯界面：验证方式、提交中、错误、是否已通过都来自宿主 ViewModel 的 [state]（见 `SecurityVerifier`）。
 * 弹层只保留输入框内容、显示密码、当前页签等瞬态。验证通过后弹层先收起，收完再回调 [onVerified]。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityVerifySheet(
    state: SecurityVerifyState,
    onSubmit: (method: String, password: String, code: String) -> Unit,
    onClearError: () -> Unit,
    onVerified: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val prompt = state.prompt

    var selectedTab by remember(prompt) { mutableIntStateOf(0) }
    var password by remember(prompt) { mutableStateOf("") }
    var passwordVisible by remember(prompt) { mutableStateOf(false) }
    var code by remember(prompt) { mutableStateOf("") }

    val supportedMethods = state.methods
    val currentMethod = supportedMethods.getOrNull(selectedTab.coerceIn(0, (supportedMethods.size - 1).coerceAtLeast(0)))
    val submitting = state.isSubmitting
    val error = state.error

    AppBottomSheet(
        // 已验证通过时由下面的收起流程收尾，不当作取消。
        onDismissRequest = { if (!submitting && !state.isVerified) onDismiss() },
        title = prompt.title,
        subtitle = prompt.subtitle ?: "敏感操作需要验证当前账号身份",
    ) {
        if (state.isVerified) {
            LaunchedEffect(Unit) { close(onVerified) }
        }
        val submitAndClose = { currentMethod?.let { onSubmit(it, password, code) } ?: Unit }
        when {
            state.isLoadingMethods -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = colors.primary,
                    )
                }
            }
            state.loadError != null -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = state.loadError,
                        color = colors.crit,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    AppSecondaryButton(
                        text = "关闭",
                        onClick = { close() },
                        modifier = Modifier.fillMaxWidth(),
                        large = true,
                    )
                }
            }
            supportedMethods.isEmpty() -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "当前账号没有可用的密码或两步验证方式，请前往网页端完成此操作。",
                        color = colors.ink2,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    AppSecondaryButton(
                        text = "知道了",
                        onClick = { close() },
                        modifier = Modifier.fillMaxWidth(),
                        large = true,
                    )
                }
            }
            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (supportedMethods.size > 1) {
                        SegmentedControl(
                            options = supportedMethods.map {
                                if (it == SecurityVerifyMethod.PASSWORD) "密码验证" else "两步验证码"
                            },
                            selectedIndex = selectedTab.coerceIn(0, supportedMethods.lastIndex),
                            onSelect = {
                                selectedTab = it
                                onClearError()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (currentMethod == SecurityVerifyMethod.PASSWORD) {
                        FormTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                onClearError()
                            },
                            label = "当前账号密码",
                            placeholder = "输入登录密码",
                            error = error,
                            enabled = !submitting,
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { submitAndClose() }),
                            trailing = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) {
                                            Icons.Outlined.VisibilityOff
                                        } else {
                                            Icons.Outlined.Visibility
                                        },
                                        contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                                        tint = colors.ink2,
                                    )
                                }
                            },
                        )
                    } else {
                        FormTextField(
                            value = code,
                            onValueChange = {
                                code = it
                                onClearError()
                            },
                            label = "两步验证码",
                            placeholder = "输入 6 位动态码或备用码",
                            error = error,
                            enabled = !submitting,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { submitAndClose() }),
                        )
                    }

                    Spacer(Modifier.height(4.dp))
                    AppPrimaryButton(
                        text = if (submitting) "验证中…" else "确认验证",
                        onClick = submitAndClose,
                        loading = submitting,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
