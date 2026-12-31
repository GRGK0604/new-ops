package com.newapi.ops.ui.admin.system

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.PartialSaveException
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.ReadGeneration
import com.newapi.ops.util.runSuspendCatching
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SystemSettingsState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val options: Map<String, String> = emptyMap(),
    val savingKeys: Set<String> = emptySet(),
    val sheet: SheetSubmitState = SheetSubmitState(),
    val settingsDraft: SettingsDraft? = null,
    val message: UiMessage? = null,
) {
    fun boolOf(key: String, default: Boolean = false): Boolean =
        options[key]?.equals("true", ignoreCase = true) ?: default

    fun stringOf(key: String, default: String = ""): String =
        options[key] ?: default

    fun longOf(key: String, default: Long = 0L): Long =
        options[key]?.trim()?.toLongOrNull() ?: default
}

class SystemSettingsViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(SystemSettingsState())
    val state: StateFlow<SystemSettingsState> = _state.asStateFlow()
    private val reads = ReadGeneration()
    // 部分保存后若回读也失败，未确认的键即使改回原值，也必须提交或重新读到才能确认。
    private var unconfirmedCheckinKeys: Set<String> = emptySet()

    val statuses = container.statuses

    init {
        load(showSkeleton = true)
    }

    fun refresh() = load(showSkeleton = false)

    private fun load(showSkeleton: Boolean) {
        if (_state.value.savingKeys.isNotEmpty()) return
        val token = reads.startRead()
        viewModelScope.launch {
            if (!reads.isCurrent(token)) return@launch
            _state.update {
                it.copy(
                    isLoading = showSkeleton && it.options.isEmpty(),
                    isRefreshing = !showSkeleton,
                    error = if (showSkeleton) null else it.error,
                )
            }
            try {
                val map = apis.optionApi.getOptionsMap()
                if (!reads.isCurrent(token)) return@launch
                unconfirmedCheckinKeys = unconfirmedCheckinKeys - map.keys
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = null,
                        options = map,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!reads.isCurrent(token)) return@launch
                val msg = shortenServerMessage(e.message ?: "加载系统设置失败")
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = if (it.options.isEmpty()) msg else null,
                        message = if (it.options.isNotEmpty()) UiMessage(msg) else null,
                    )
                }
            }
        }
    }

    // 保存期间不发起整页读取。旧请求无论成功或失败，都不能覆盖写入或新请求的加载态。
    private fun invalidateLoad() {
        reads.invalidate()
        _state.update { it.copy(isLoading = false, isRefreshing = false) }
    }

    fun toggleBool(key: String, shortName: String) {
        if (key in _state.value.savingKeys) return
        invalidateLoad()
        val prevRaw = _state.value.options[key]
        val prevBool = _state.value.boolOf(key)
        val nextBool = !prevBool
        val nextRaw = nextBool.toString()

        _state.update {
            it.copy(
                options = it.options + (key to nextRaw),
                savingKeys = it.savingKeys + key,
            )
        }

        viewModelScope.launch {
            try {
                apis.optionApi.updateOption(key, nextRaw)
                emitMessage(if (nextBool) "已开启$shortName" else "已关闭$shortName")
                refreshStatusIfNeeded(key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                revertOption(key, prevRaw)
                emitMessage(shortenServerMessage(e.message ?: "保存失败，已恢复原值"))
            } finally {
                _state.update { it.copy(savingKeys = it.savingKeys - key) }
            }
        }
    }

    fun updateString(
        key: String,
        newValue: String,
        successMessage: String,
        fromSheet: Boolean = false,
    ) {
        if (key in _state.value.savingKeys || (fromSheet && _state.value.sheet.isSubmitting)) return
        invalidateLoad()
        val prevRaw = _state.value.options[key]

        _state.update {
            it.copy(
                options = it.options + (key to newValue),
                savingKeys = it.savingKeys + key,
                sheet = if (fromSheet) it.sheet.started() else it.sheet,
            )
        }

        viewModelScope.launch {
            try {
                apis.optionApi.updateOption(key, newValue)
                if (fromSheet) {
                    _state.update { it.copy(sheet = it.sheet.succeeded()) }
                }
                emitMessage(successMessage)
                refreshStatusIfNeeded(key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                revertOption(key, prevRaw)
                val msg = shortenServerMessage(e.message ?: "保存失败，已恢复原值")
                if (fromSheet) {
                    _state.update { it.copy(sheet = it.sheet.failed(msg)) }
                } else {
                    emitMessage(msg)
                }
            } finally {
                _state.update {
                    it.copy(
                        savingKeys = it.savingKeys - key,
                        sheet = if (fromSheet) it.sheet.idle() else it.sheet,
                    )
                }
            }
        }
    }

    fun updateCheckinQuotaRange(minQuota: Long, maxQuota: Long) {
        val current = _state.value
        val minimum = KEY_CHECKIN_MIN to minQuota.toString()
        val maximum = KEY_CHECKIN_MAX to maxQuota.toString()
        // 逐键写入时先扩大区间。上次上限写入结果未知时，用已确认的下限判断能否先写上限。
        val maxFirst = if (KEY_CHECKIN_MAX in unconfirmedCheckinKeys) {
            maxQuota >= current.longOf(KEY_CHECKIN_MIN)
        } else {
            minQuota > current.longOf(KEY_CHECKIN_MAX)
        }
        val desired = if (maxFirst) mapOf(maximum, minimum) else mapOf(minimum, maximum)
        if (current.sheet.isSubmitting || desired.keys.any { it in current.savingKeys }) return
        val writes = desired.filter { (key, value) ->
            key in unconfirmedCheckinKeys || current.options[key] != value
        }.toList()
        if (writes.isEmpty()) {
            _state.update { it.copy(sheet = it.sheet.succeeded()) }
            emitMessage("签到奖励额度范围未变化")
            return
        }
        invalidateLoad()
        // 草稿留在弹层，options 只记录已确认的额度，防止重试时把未写入的值当成已保存。
        _state.update {
            it.copy(
                savingKeys = it.savingKeys + desired.keys,
                sheet = it.sheet.started(),
            )
        }

        viewModelScope.launch {
            try {
                apis.optionApi.updateOptionsInOrder(writes)
                unconfirmedCheckinKeys = emptySet()
                _state.update { it.copy(options = it.options + desired, sheet = it.sheet.succeeded()) }
                emitMessage("已更新签到奖励额度范围")
            } catch (e: CancellationException) {
                throw e
            } catch (e: PartialSaveException) {
                // 在同一提交内等待回读，只合并这两个键，避免覆盖其他设置的并发写入。
                val confirmed = desired.filterKeys { it in e.savedKeys }
                val recovered = runSuspendCatching {
                    apis.optionApi.getOptionsMap().filterKeys { it in desired }
                }.getOrNull()?.takeIf { map -> desired.keys.all { map[it]?.trim()?.toLongOrNull() != null } }
                unconfirmedCheckinKeys = if (recovered == null) e.pendingKeys.toSet() else emptySet()
                val message = e.describe(::checkinKeyLabel) +
                    if (recovered == null) "。重新读取额度失败，已保留上次确认的值，请重试" else ""
                _state.update {
                    it.copy(
                        options = it.options + (recovered ?: confirmed),
                        sheet = it.sheet.failed(message),
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(sheet = it.sheet.failed(shortenServerMessage(e.message ?: "更新签到额度失败"))) }
            } finally {
                _state.update {
                    it.copy(
                        savingKeys = it.savingKeys - KEY_CHECKIN_MIN - KEY_CHECKIN_MAX,
                        sheet = it.sheet.idle(),
                    )
                }
            }
        }
    }

    fun setSettingsDraft(draft: SettingsDraft?) {
        _state.update {
            if (it.sheet.isSubmitting) it else it.copy(settingsDraft = draft, sheet = it.sheet.clearedError())
        }
    }

    private fun revertOption(key: String, prevRaw: String?) {
        _state.update { cur ->
            val next = if (prevRaw == null) cur.options - key else cur.options + (key to prevRaw)
            cur.copy(options = next)
        }
    }

    private fun refreshStatusIfNeeded(key: String) {
        if (key in STATUS_SYNC_KEYS) {
            val site = container.siteStore.getSite(siteId) ?: return
            viewModelScope.launch {
                runSuspendCatching { container.refreshStatus(site) }
            }
        }
    }

    private fun checkinKeyLabel(key: String): String = when (key) {
        KEY_CHECKIN_MIN -> "签到最小额度"
        KEY_CHECKIN_MAX -> "签到最大额度"
        else -> key
    }

    fun clearMessage(id: Long) {
        _state.update { cur -> if (cur.message?.id == id) cur.copy(message = null) else cur }
    }

    private fun emitMessage(text: String) {
        _state.update { it.copy(message = UiMessage(text)) }
    }

    companion object {
        const val KEY_SYSTEM_NAME = "SystemName"
        const val KEY_QUOTA_DISPLAY_TYPE = "general_setting.quota_display_type"
        const val KEY_REGISTER_ENABLED = "RegisterEnabled"
        const val KEY_PASSWORD_LOGIN = "PasswordLoginEnabled"
        const val KEY_PASSWORD_REGISTER = "PasswordRegisterEnabled"
        const val KEY_EMAIL_VERIFICATION = "EmailVerificationEnabled"
        const val KEY_CHECKIN_ENABLED = "checkin_setting.enabled"
        const val KEY_CHECKIN_MIN = "checkin_setting.min_quota"
        const val KEY_CHECKIN_MAX = "checkin_setting.max_quota"
        const val KEY_DATA_EXPORT = "DataExportEnabled"
        const val KEY_LOG_CONSUME = "LogConsumeEnabled"
        const val KEY_AUTO_DISABLE_CH = "AutomaticDisableChannelEnabled"
        const val KEY_AUTO_ENABLE_CH = "AutomaticEnableChannelEnabled"
        const val KEY_DEFAULT_AUTO_GROUP = "DefaultUseAutoGroup"

        private val STATUS_SYNC_KEYS = setOf(
            KEY_SYSTEM_NAME,
            KEY_QUOTA_DISPLAY_TYPE,
            KEY_REGISTER_ENABLED,
            KEY_PASSWORD_LOGIN,
            KEY_PASSWORD_REGISTER,
            KEY_EMAIL_VERIFICATION,
            KEY_CHECKIN_ENABLED,
            KEY_DATA_EXPORT,
            KEY_DEFAULT_AUTO_GROUP,
        )

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { SystemSettingsViewModel(container, session) }
        }
    }
}
