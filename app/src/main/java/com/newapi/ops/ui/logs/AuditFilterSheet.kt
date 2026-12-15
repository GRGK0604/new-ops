package com.newapi.ops.ui.logs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.AuditResult
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSecondaryButton
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormNote
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.theme.AppTheme

/**
 * 「管理」下的筛选：分类、结果；管理员的全站视角另有用户名（精确匹配）。时间范围沿用顶部时间条。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AuditFilterSheet(
    state: LogsState,
    onApply: (AuditCategory?, AuditResult, String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    var category by remember(state.auditCategory) { mutableStateOf(state.auditCategory) }
    var result by remember(state.auditResult) { mutableStateOf(state.auditResult) }
    var usernameInput by remember(state.auditUsername) { mutableStateOf(state.auditUsername) }

    // 旧版服务端（没有审计接口）的「管理」走 `/api/log/?type=3`：分类只有「操作」（type=3）与「登录」（type=7），
    // 没有结果筛选；管理员可按用户名筛选。
    val legacy = state.manageLegacy
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = if (legacy) "筛选管理日志" else "筛选审计日志",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (legacy) Column {
                FieldLabel("分类")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SelectableChip(label = "操作", selected = category == null, onClick = { category = null })
                    SelectableChip(
                        label = AuditCategory.Login.label,
                        selected = category == AuditCategory.Login,
                        onClick = { category = AuditCategory.Login },
                    )
                }
                FormNote(text = legacyCategoryHint(category), isError = false)
            } else Column {
                FieldLabel("分类")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SelectableChip(label = "全部", selected = category == null, onClick = { category = null })
                    AuditCategory.entries.forEach { c ->
                        SelectableChip(label = c.label, selected = category == c, onClick = { category = c })
                    }
                }
                FormNote(text = categoryHint(category), isError = false)
            }

            if (!legacy) Column {
                FieldLabel("结果")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AuditResult.entries.forEach { r ->
                        SelectableChip(label = r.label, selected = result == r, onClick = { result = r })
                    }
                }
            }

            if (state.canFilterAuditUser) {
                FormTextField(
                    value = usernameInput,
                    onValueChange = { usernameInput = it },
                    label = "用户名",
                    placeholder = "精确匹配用户名，留空不限",
                )
            }
            if (legacy) {
                FormNote(text = "服务端为旧版，没有审计日志：这里显示普通日志里的管理与登录记录，不能按结果筛选", isError = false)
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = colors.line)
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppSecondaryButton(
                text = "重置",
                onClick = {
                    onReset()
                    close()
                },
                large = true,
                modifier = Modifier.weight(1f),
            )
            AppPrimaryButton(
                text = "查看结果",
                onClick = {
                    onApply(category, result, usernameInput)
                    close()
                },
                large = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun legacyCategoryHint(category: AuditCategory?): String =
    if (category == AuditCategory.Login) "登录成功的记录" else "管理员对渠道、用户等的操作，以及令牌、两步验证等账户安全操作"

private fun categoryHint(category: AuditCategory?): String? = when (category) {
    null -> null
    AuditCategory.Login -> "登录成功的记录（服务端不记录登录失败）"
    AuditCategory.Security -> "令牌增删改、两步验证、改密码、安全验证等账户操作"
    AuditCategory.Operation -> "管理员对渠道、用户、兑换码、系统设置等的操作"
    AuditCategory.AccessToken -> "使用面板访问令牌（PAT）发起的请求"
}
