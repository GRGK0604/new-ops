package com.newapi.ops.ui.login

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSecondaryButton
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.NoteBox
import com.newapi.ops.ui.components.SubBarIconButton
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.bottomBarWindowInsets
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.components.SiteAvatar
import com.newapi.ops.ui.components.SiteRowLabels
import com.newapi.ops.ui.components.siteSubtitle

@Composable
fun LoginScreen(
    container: AppContainer,
    initialUrl: String?,
    reloginSiteId: String?,
    loginNonce: Int,
    canNavigateBack: Boolean,
    savedSites: List<Site>,
    onBack: () -> Unit,
    onSelectExistingSite: (String) -> Unit,
    onLoginSuccess: () -> Unit,
    snackbarHostState: SnackbarHostState? = null,
    showSnackbarHost: Boolean = true,
    onOpenSettings: (() -> Unit)? = null,
) {
    val vmKey = remember(initialUrl, reloginSiteId, loginNonce, canNavigateBack) {
        "login_${initialUrl.orEmpty()}_${reloginSiteId.orEmpty()}_${canNavigateBack}_$loginNonce"
    }
    val viewModel: LoginViewModel = viewModel(
        key = vmKey,
        factory = LoginViewModel.factory(container, initialUrl, reloginSiteId),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = AppTheme.colors

    LaunchedEffect(state.loginCompleted) {
        if (state.loginCompleted) {
            onLoginSuccess()
        }
    }

    val title = when (state.step) {
        LoginStep.SiteUrl -> if (canNavigateBack) "添加站点" else "连接站点"
        LoginStep.Credentials -> "登录账户"
        LoginStep.TwoFactor -> "两步验证"
    }

    SubPageScaffold(
        title = title,
        onBack = when {
            state.step == LoginStep.TwoFactor -> viewModel::backToCredentials
            state.step == LoginStep.Credentials -> viewModel::editSiteUrl
            canNavigateBack -> {
                {
                    viewModel.editSiteUrl()
                    onBack()
                }
            }
            else -> null
        },
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
        actions = {
            if (onOpenSettings != null) {
                SubBarIconButton(
                    icon = Icons.Outlined.Settings,
                    contentDescription = "应用设置",
                    onClick = onOpenSettings,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .bottomBarWindowInsets()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            AnimatedContent(
                targetState = state.step,
                transitionSpec = { Motion.contentSwap() },
                label = "login_step",
            ) { step ->
                when (step) {
                    LoginStep.SiteUrl -> {
                        val loggedInSites = remember(savedSites) { savedSites.filter { it.isLoggedIn } }
                        SiteUrlStep(
                            state = state,
                            savedLoggedInSites = loggedInSites,
                            onUrlChange = viewModel::onUrlChange,
                            onConnect = viewModel::connectSite,
                            onSelectSite = { id ->
                                viewModel.editSiteUrl()
                                onSelectExistingSite(id)
                            },
                        )
                    }
                    LoginStep.Credentials -> CredentialsStep(
                        state = state,
                        onUsernameChange = viewModel::onUsernameChange,
                        onPasswordChange = viewModel::onPasswordChange,
                        onEditUrl = viewModel::editSiteUrl,
                        onSubmit = viewModel::submitLogin,
                    )
                    LoginStep.TwoFactor -> TwoFactorStep(
                        state = state,
                        onCodeChange = viewModel::onTwoFaCodeChange,
                        onSubmit = viewModel::submitTwoFactor,
                        onBack = viewModel::backToCredentials,
                    )
                }
            }
        }
    }
}

@Composable
private fun SiteUrlStep(
    state: LoginUiState,
    savedLoggedInSites: List<Site>,
    onUrlChange: (String) -> Unit,
    onConnect: () -> Unit,
    onSelectSite: (String) -> Unit,
) {
    val colors = AppTheme.colors
    Column {
        Text(
            text = "New-API 管理端",
            color = colors.ink,
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "输入你的 New-API 服务地址，我们会先验证站点状态与登录方式。",
            color = colors.ink2,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(24.dp))

        FormTextField(
            value = state.urlInput,
            onValueChange = onUrlChange,
            label = "站点地址",
            placeholder = "https://api.example.com",
            hint = "支持 HTTPS 或局域网 HTTP，未写协议默认按 https:// 处理",
            enabled = !state.isLoading,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onConnect() }),
        )

        if (!state.error.isNullOrBlank()) {
            Spacer(Modifier.height(14.dp))
            NoticeBanner(text = state.error)
        }

        Spacer(Modifier.height(24.dp))
        AppPrimaryButton(
            text = "连接站点",
            onClick = onConnect,
            loading = state.isLoading,
            enabled = state.urlInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )

        if (savedLoggedInSites.isNotEmpty()) {
            Spacer(Modifier.height(28.dp))
            Text(
                text = "或切换到已登录站点",
                color = colors.ink3,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                savedLoggedInSites.forEach { site ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.bg2)
                            .clickable { onSelectSite(site.id) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SiteAvatar(initial = site.initial, highlighted = false, size = 34.dp)
                        SiteRowLabels(
                            title = site.name,
                            subtitle = siteSubtitle(site),
                            titleStyle = MaterialTheme.typography.titleSmall,
                            subtitleStyle = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CredentialsStep(
    state: LoginUiState,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onEditUrl: () -> Unit,
    onSubmit: () -> Unit,
) {
    val colors = AppTheme.colors
    var passwordVisible by remember { mutableStateOf(false) }
    val status = state.siteStatus
    val siteName = status?.systemName?.ifBlank { state.normalizedUrl } ?: state.normalizedUrl

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(colors.bg2)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = siteName,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                val meta = buildString {
                    append(state.normalizedUrl.removePrefix("https://").removePrefix("http://"))
                    if (!status?.version.isNullOrBlank()) {
                        append(" · ")
                        append(status?.version)
                    }
                }
                Text(
                    text = meta,
                    color = colors.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            TextButton(onClick = onEditUrl, enabled = !state.isLoading) {
                Text("更换", color = colors.primary, fontWeight = FontWeight.Medium)
            }
        }

        if (state.isTurnstileBlocked) {
            Spacer(Modifier.height(14.dp))
            NoticeBanner(
                text = "该站点启用了 Turnstile 人机验证，客户端暂不支持 Turnstile 登录。请在站点关闭 Turnstile 后再试，或更换其他站点。",
            )
        } else if (state.isPasswordLoginDisabled) {
            Spacer(Modifier.height(14.dp))
            NoticeBanner(
                text = "该站点已关闭密码登录，暂时无法通过账号密码登录。",
            )
        }

        val canSubmitCredentials = !state.isTurnstileBlocked && !state.isPasswordLoginDisabled

        Spacer(Modifier.height(18.dp))
        FormTextField(
            value = state.username,
            onValueChange = onUsernameChange,
            label = "用户名或邮箱",
            placeholder = "请输入用户名",
            enabled = canSubmitCredentials && !state.isLoading,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
            ),
        )

        Spacer(Modifier.height(16.dp))
        FormTextField(
            value = state.password,
            onValueChange = onPasswordChange,
            label = "密码",
            placeholder = "请输入密码",
            hint = if (status?.passwordLoginEncryptionEnabled == true) {
                "该站点已开启登录密码 RSA-OAEP 加密传输"
            } else {
                "若账户开启了两步验证，将在下一步输入验证码"
            },
            enabled = canSubmitCredentials && !state.isLoading,
            visualTransformation = if (passwordVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = { if (canSubmitCredentials) onSubmit() },
            ),
            trailing = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                        tint = colors.ink3,
                    )
                }
            },
        )

        if (!state.error.isNullOrBlank()) {
            Spacer(Modifier.height(14.dp))
            NoticeBanner(text = state.error)
        }

        Spacer(Modifier.height(24.dp))
        AppPrimaryButton(
            text = "登录",
            onClick = onSubmit,
            loading = state.isLoading,
            enabled = canSubmitCredentials && state.username.isNotBlank() && state.password.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TwoFactorStep(
    state: LoginUiState,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = AppTheme.colors
    Column {
        Text(
            text = "需要两步验证",
            color = colors.ink,
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "请输入验证器应用生成的 6 位动态验证码，或使用一次性备份码。",
            color = colors.ink2,
            style = MaterialTheme.typography.bodyMedium,
        )

        if (!state.twoFaUnavailableReason.isNullOrBlank()) {
            Spacer(Modifier.height(14.dp))
            NoticeBanner(text = state.twoFaUnavailableReason)
        }

        Spacer(Modifier.height(20.dp))
        FormTextField(
            value = state.twoFaCode,
            onValueChange = onCodeChange,
            label = "验证码",
            placeholder = "6 位数字或备份码",
            enabled = state.twoFaUnavailableReason == null && !state.isLoading,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        )

        if (!state.error.isNullOrBlank()) {
            Spacer(Modifier.height(14.dp))
            NoticeBanner(text = state.error)
        }

        Spacer(Modifier.height(24.dp))
        AppPrimaryButton(
            text = "验证并登录",
            onClick = onSubmit,
            loading = state.isLoading,
            enabled = state.twoFaUnavailableReason == null && state.twoFaCode.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        AppSecondaryButton(
            text = "返回修改账号",
            onClick = onBack,
            enabled = !state.isLoading,
            large = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun NoticeBanner(
    text: String,
) {
    NoteBox(
        text = text,
        icon = Icons.Default.ErrorOutline,
        critical = true,
    )
}
