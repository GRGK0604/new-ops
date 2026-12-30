package com.newapi.ops.ui.channels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.components.AdvancedSection
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormNote
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.Stepper
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.theme.PillInputMonoStyle

private fun summaryOf(count: Int, locked: Boolean): String? = when {
    locked -> "已锁定"
    count > 0 -> "已设置 $count 项"
    else -> null
}

private val HttpProtocolLabels = HttpProtocol.entries.map { it.label }

@Composable
internal fun ChannelExtendedSections(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    sections: FormSectionExpansion,
    update: ExtendedUpdate,
    onRequestRisk: (RiskConfirm) -> Unit,
    testAndNotes: @Composable () -> Unit,
) {
    // 一组折叠条紧挨着排，像一份目录；每组收起时右侧写着设置了几项。
    Column(modifier = Modifier.fillMaxWidth()) {
        Section(
            section = FormSection.TestAndNotes,
            sections = sections,
            summary = summaryOf(
                listOf(
                    state.testModel.isNotBlank(),
                    !state.autoBan,
                    state.tag.isNotBlank(),
                    state.remark.isNotBlank(),
                ).count { it },
                locked = false,
            ),
        ) {
            testAndNotes()
        }

        RequestSection(state, sections, update)
        OverridesSection(state, sections, targets, update)
        PassthroughSection(state, sections, update)
        UpstreamModelsSection(state, sections, update)
        NetworkSection(state, sections, targets, update)
        RiskSection(state, sections, update, onRequestRisk)
    }
}

@Composable
private fun RequestSection(
    state: ChannelFormState,
    sections: FormSectionExpansion,
    update: ExtendedUpdate,
) {
    val vis = state.visibility
    val ext = state.extended
    val setting = ext.setting
    val settings = ext.settings
    val editable = !state.isSaving
    val settingLocked = state.rawJsonPreservation.settingMalformed
    val settingsLocked = state.rawJsonPreservation.settingsMalformed
    val settingEditable = editable && !settingLocked
    val settingsEditable = editable && !settingsLocked
    Section(
        section = FormSection.Request,
        sections = sections,
        summary = summaryOf(
            vis.configuredCount(FormSection.Request),
            locked = settingLocked && settingsLocked,
        ),
    ) {
        SystemPromptFields(state, settingEditable, update)
        ToggleRow(
            title = "思维到内容",
            subtitle = "把 reasoning_content 转成 content 里的 <think> 标签",
            checked = setting.thinkingToContent,
            onCheckedChange = { on -> update { it.updateSetting { s -> s.copy(thinkingToContent = on) } } },
            enabled = settingEditable,
        )
        if (vis.shows(SettingSpecs.forceFormat)) {
            ToggleRow(
                title = "强制格式化",
                subtitle = "把响应整理成标准 OpenAI 格式",
                checked = setting.forceFormat,
                onCheckedChange = { on -> update { it.updateSetting { s -> s.copy(forceFormat = on) } } },
                enabled = settingEditable,
            )
        }
        if (vis.shows(OtherSettingsSpecs.ollamaOpenaiChat)) {
            ToggleRow(
                title = "使用 OpenAI 兼容对话接口",
                subtitle = "改走 Ollama 的 /v1/chat/completions",
                checked = settings.ollamaOpenaiChat,
                onCheckedChange = { on -> update { it.updateSettings { s -> s.copy(ollamaOpenaiChat = on) } } },
                enabled = settingsEditable,
            )
        }
        if (vis.shows(SettingSpecs.responsesWebsocketEnabled)) {
            ToggleRow(
                title = "Responses WebSocket",
                subtitle = "需要上游支持 WebSocket",
                checked = setting.responsesWebsocketEnabled,
                onCheckedChange = { on -> update { it.updateSetting { s -> s.copy(responsesWebsocketEnabled = on) } } },
                enabled = settingEditable,
            )
        }
        ToggleRow(
            title = "跳过异步任务轮询延迟",
            subtitle = "查询异步任务结果时不等待轮询间隔",
            checked = settings.disableTaskPollingSleep,
            onCheckedChange = { on -> update { it.updateSettings { s -> s.copy(disableTaskPollingSleep = on) } } },
            enabled = settingsEditable,
        )
    }
}

@Composable
private fun OverridesSection(
    state: ChannelFormState,
    sections: FormSectionExpansion,
    targets: ChannelFormErrorTargets,
    update: ExtendedUpdate,
) {
    val ext = state.extended
    val editable = !state.isSaving
    Section(
        section = FormSection.Overrides,
        sections = sections,
        summary = summaryOf(
            listOf(ext.statusCodeMapping, ext.paramOverride, ext.headerOverride).count { it.isNotBlank() },
            locked = false,
        ),
    ) {
        JsonField(
            field = ChannelFormField.StatusCodeMapping,
            targets = targets,
            value = ext.statusCodeMapping,
            onValueChange = { v -> update { it.copy(statusCodeMapping = v) } },
            label = "状态码映射",
            placeholder = "{\"400\": \"500\"}",
            hint = "把上游返回的状态码改成另一个，键和值都是 100–599",
            error = state.errors[ChannelFormField.StatusCodeMapping],
            enabled = editable,
        )
        JsonField(
            field = ChannelFormField.ParamOverride,
            targets = targets,
            value = ext.paramOverride,
            onValueChange = { v -> update { it.copy(paramOverride = v) } },
            label = "参数覆盖",
            placeholder = "{\"temperature\": 0.7}",
            hint = "转发前改写请求体里的参数",
            error = state.errors[ChannelFormField.ParamOverride],
            enabled = editable,
        )
        JsonField(
            field = ChannelFormField.HeaderOverride,
            targets = targets,
            value = ext.headerOverride,
            onValueChange = { v -> update { it.copy(headerOverride = v) } },
            label = "请求头覆盖",
            placeholder = "{\"User-Agent\": \"my-app/1.0\"}",
            hint = "可用 {api_key}、{client_header:名称} 取值；{\"*\": true} 透传客户端的全部请求头，会把客户端信息暴露给上游",
            error = state.errors[ChannelFormField.HeaderOverride],
            enabled = editable,
        )
    }
}

@Composable
private fun PassthroughSection(
    state: ChannelFormState,
    sections: FormSectionExpansion,
    update: ExtendedUpdate,
) {
    val vis = state.visibility
    val ext = state.extended
    val settings = ext.settings
    val editable = !state.isSaving
    val settingsLocked = state.rawJsonPreservation.settingsMalformed
    val settingsEditable = editable && !settingsLocked
    if (vis.showsSection(FormSection.Passthrough)) {
        Section(
            section = FormSection.Passthrough,
            sections = sections,
            summary = summaryOf(
                vis.configuredCount(FormSection.Passthrough),
                locked = settingsLocked,
            ),
        ) {
            PassthroughToggle(vis.shows(OtherSettingsSpecs.allowServiceTier), "允许透传 service_tier", "可能让上游按更高的服务档位计费", settings.allowServiceTier, settingsEditable) {
                update { c -> c.updateSettings { s -> s.copy(allowServiceTier = it) } }
            }
            PassthroughToggle(vis.shows(OtherSettingsSpecs.disableStore), "禁止透传 store", "不把 store 字段转给上游", settings.disableStore, settingsEditable) {
                update { c -> c.updateSettings { s -> s.copy(disableStore = it) } }
            }
            PassthroughToggle(vis.shows(OtherSettingsSpecs.allowSafetyIdentifier), "允许透传 safety_identifier", null, settings.allowSafetyIdentifier, settingsEditable) {
                update { c -> c.updateSettings { s -> s.copy(allowSafetyIdentifier = it) } }
            }
            PassthroughToggle(vis.shows(OtherSettingsSpecs.allowIncludeObfuscation), "允许透传 include 用量混淆", null, settings.allowIncludeObfuscation, settingsEditable) {
                update { c -> c.updateSettings { s -> s.copy(allowIncludeObfuscation = it) } }
            }
            PassthroughToggle(vis.shows(OtherSettingsSpecs.allowInferenceGeo), "允许透传 inference_geo", null, settings.allowInferenceGeo, settingsEditable) {
                update { c -> c.updateSettings { s -> s.copy(allowInferenceGeo = it) } }
            }
            PassthroughToggle(vis.shows(OtherSettingsSpecs.allowSpeed), "允许透传 speed", null, settings.allowSpeed, settingsEditable) {
                update { c -> c.updateSettings { s -> s.copy(allowSpeed = it) } }
            }
            PassthroughToggle(vis.shows(OtherSettingsSpecs.claudeBetaQuery), "允许透传 Claude beta 查询参数", null, settings.claudeBetaQuery, settingsEditable) {
                update { c -> c.updateSettings { s -> s.copy(claudeBetaQuery = it) } }
            }
        }
    }
}

@Composable
private fun UpstreamModelsSection(
    state: ChannelFormState,
    sections: FormSectionExpansion,
    update: ExtendedUpdate,
) {
    val vis = state.visibility
    val ext = state.extended
    val settings = ext.settings
    val editable = !state.isSaving
    val settingsLocked = state.rawJsonPreservation.settingsMalformed
    val settingsEditable = editable && !settingsLocked
    if (vis.showsSection(FormSection.UpstreamModels)) {
        Section(
            section = FormSection.UpstreamModels,
            sections = sections,
            summary = summaryOf(
                vis.configuredCount(FormSection.UpstreamModels),
                locked = settingsLocked,
            ),
        ) {
            ToggleRow(
                title = "检测上游模型更新",
                subtitle = "定期检查上游新增的模型",
                checked = settings.upstreamModelUpdateCheckEnabled,
                onCheckedChange = { on -> update { it.updateSettings { s -> s.copy(upstreamModelUpdateCheckEnabled = on) } } },
                enabled = settingsEditable,
            )
            ToggleRow(
                title = "自动同步上游模型",
                subtitle = if (settings.upstreamModelUpdateCheckEnabled) "发现新模型时自动加入这个渠道" else "先打开上面的检测",
                checked = settings.upstreamModelUpdateAutoSyncEnabled,
                onCheckedChange = { on -> update { it.updateSettings { s -> s.copy(upstreamModelUpdateAutoSyncEnabled = on) } } },
                enabled = settingsEditable && settings.upstreamModelUpdateCheckEnabled,
            )
            Spacer(Modifier.height(6.dp))
            FormTextField(
                value = settings.upstreamModelUpdateIgnoredModels,
                onValueChange = { v -> update { it.updateSettings { s -> s.copy(upstreamModelUpdateIgnoredModels = v) } } },
                label = "忽略的上游模型",
                placeholder = "gpt-4.1-nano,regex:^claude-.*$",
                hint = "英文逗号分隔；regex: 开头的按正则匹配",
                enabled = settingsEditable,
                textStyle = PillInputMonoStyle,
                keyboardOptions = CodeKeyboard,
            )
        }
    }
}

@Composable
private fun NetworkSection(
    state: ChannelFormState,
    sections: FormSectionExpansion,
    targets: ChannelFormErrorTargets,
    update: ExtendedUpdate,
) {
    val vis = state.visibility
    val ext = state.extended
    val setting = ext.setting
    val editable = !state.isSaving
    val settingLocked = state.rawJsonPreservation.settingMalformed
    val settingEditable = editable && !settingLocked
    Section(
        section = FormSection.Network,
        sections = sections,
        summary = summaryOf(
            vis.configuredCount(FormSection.Network),
            locked = settingLocked,
        ),
    ) {
        FormTextField(
            value = setting.proxy,
            onValueChange = { v -> update { it.updateSetting { s -> s.copy(proxy = v) } } },
            label = "网络代理",
            placeholder = "socks5://proxy.example.com:1080",
            hint = "转发给上游的请求经这个代理发出；支持 http、https、socks5、socks5h",
            error = state.errors[ChannelFormField.Proxy],
            enabled = settingEditable,
            textStyle = PillInputMonoStyle,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            revealTarget = targets[ChannelFormField.Proxy],
        )
        Spacer(Modifier.height(6.dp))
        LabeledSegments(
            label = "HTTP 协议",
            options = HttpProtocolLabels,
            selectedIndex = setting.httpProtocol.ordinal,
            onSelect = { i -> update { it.updateSetting { s -> s.copy(httpProtocol = HttpProtocol.entries[i]) } } },
            enabled = settingEditable,
        )
        Spacer(Modifier.height(6.dp))
        val http1 = setting.httpProtocol == HttpProtocol.Http1
        Column(modifier = Modifier.fillMaxWidth()) {
            FieldLabel("HTTP/2 连接分片")
            val locked = http1 || !settingEditable
            Stepper(
                value = setting.http2ConnectionShards,
                onValueChange = { v -> update { it.updateSetting { s -> s.copy(http2ConnectionShards = v) } } },
                // 锁定时上下限都收到当前值，两个按钮一起变灰。
                minValue = if (locked) setting.http2ConnectionShards else 1,
                maxValue = if (locked) setting.http2ConnectionShards else MAX_HTTP2_CONNECTION_SHARDS,
                modifier = Modifier.fillMaxWidth(),
            )
            FormNote(
                text = if (http1) "HTTP/1.1 下固定为 1" else "同一上游并发很高时可以分到多条连接，1–$MAX_HTTP2_CONNECTION_SHARDS",
                isError = false,
            )
        }
    }
}

@Composable
private fun RiskSection(
    state: ChannelFormState,
    sections: FormSectionExpansion,
    update: ExtendedUpdate,
    onRequestRisk: (RiskConfirm) -> Unit,
) {
    val vis = state.visibility
    val ext = state.extended
    val setting = ext.setting
    val editable = !state.isSaving
    val settingLocked = state.rawJsonPreservation.settingMalformed
    val settingEditable = editable && !settingLocked
    Section(
        section = FormSection.Risk,
        sections = sections,
        summary = when {
            settingLocked -> "已锁定"
            else -> vis.configuredCount(FormSection.Risk).takeIf { it > 0 }?.let { "已开启 $it 项" }
        },
    ) {
        FormNote(text = "这些开关会绕过网关的保护或改变计费，打开前请看清说明。", isError = false)
        ToggleRow(
            title = "透传请求体",
            subtitle = "请求体原样转给上游：模型重定向、参数覆盖、系统提示词和格式转换都会失效",
            checked = setting.passThroughBodyEnabled,
            onCheckedChange = { on ->
                if (on) {
                    onRequestRisk(RiskConfirm.PassThroughBody)
                } else {
                    update { it.updateSetting { s -> s.copy(passThroughBodyEnabled = false) } }
                }
            },
            enabled = settingEditable,
        )
        if (vis.shows(SettingSpecs.noChargeEmptyFailure)) {
            ToggleRow(
                title = "无输出失败不扣费",
                subtitle = "上游什么都没返回时不向用户扣费；上游照样收费的话由你承担",
                checked = setting.noChargeEmptyFailure,
                onCheckedChange = { on ->
                    if (on) {
                        onRequestRisk(RiskConfirm.NoChargeEmptyFailure)
                    } else {
                        update { it.updateSetting { s -> s.copy(noChargeEmptyFailure = false) } }
                    }
                },
                enabled = settingEditable,
            )
        }
        ToggleRow(
            title = "忽略上游证书校验",
            subtitle = "接受自签名等无法通过校验的证书，只对可信的内网上游打开",
            checked = setting.tlsInsecureSkipVerify,
            onCheckedChange = { on -> update { it.updateSetting { s -> s.copy(tlsInsecureSkipVerify = on) } } },
            enabled = settingEditable,
        )
    }
}

@Composable
private fun Section(
    section: FormSection,
    sections: FormSectionExpansion,
    summary: String?,
    content: @Composable () -> Unit,
) {
    AdvancedSection(
        expanded = sections.isExpanded(section),
        onToggle = { sections.toggle(section) },
        title = section.title,
        summary = summary,
        summaryEmphasis = summary != null && summary != "已锁定",
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun PassthroughToggle(
    visible: Boolean,
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    if (!visible) return
    ToggleRow(title = title, subtitle = subtitle, checked = checked, onCheckedChange = onChange, enabled = enabled)
}

@Composable
private fun SystemPromptFields(state: ChannelFormState, settingEditable: Boolean, update: ExtendedUpdate) {
    val setting = state.extended.setting
    FormTextField(
        value = setting.systemPrompt,
        onValueChange = { v -> update { it.updateSetting { s -> s.copy(systemPrompt = v) } } },
        label = "系统提示词",
        placeholder = "这个渠道默认带上的系统提示词",
        enabled = settingEditable,
        singleLine = false,
    )
    ToggleRow(
        title = "拼接用户的系统提示词",
        subtitle = "用户也带了系统提示词时两者拼在一起；关闭时以渠道的为准",
        checked = setting.systemPromptOverride,
        onCheckedChange = { on -> update { it.updateSetting { s -> s.copy(systemPromptOverride = on) } } },
        enabled = settingEditable,
    )
}
