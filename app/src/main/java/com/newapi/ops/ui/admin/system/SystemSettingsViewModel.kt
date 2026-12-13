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

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val statuses = container.statuses

    init {
        load(showSkeleton = true)
    }


    fun refresh() = load(showSkeleton = false)

    /** 每次加载或开始保存都加一；加载结果只在代次没变时写回，避免保存前发出的旧读覆盖刚保存的值。 */
    private var loadGeneration = 0L

    private fun load(showSkeleton: Boolean) {
        val generation = ++loadGeneration
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = showSkeleton && it.options.isEmpty(),
                    isRefreshing = !showSkeleton,
                    error = if (showSkeleton) null else it.error,
                )
            }
            try {
                val map = apis.optionApi.getOptionsMap()
                if (generation != loadGeneration) {
                    _state.update { it.copy(isLoading = false, isRefreshing = false) }
                    return@launch
                }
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

    fun toggleBool(key: String, shortName: String) {
        if (key in _state.value.savingKeys) return
        loadGeneration++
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
        if (key in _state.value.savingKeys) return
        loadGeneration++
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
        if (KEY_CHECKIN_MIN in _state.value.savingKeys || KEY_CHECKIN_MAX in _state.value.savingKeys) return
        loadGeneration++
        val prevMin = _state.value.options[KEY_CHECKIN_MIN]
        val prevMax = _state.value.options[KEY_CHECKIN_MAX]

        _state.update {
            it.copy(
                options = it.options + (KEY_CHECKIN_MIN to minQuota.toString()) + (KEY_CHECKIN_MAX to maxQuota.toString()),
                savingKeys = it.savingKeys + KEY_CHECKIN_MIN + KEY_CHECKIN_MAX,
                sheet = it.sheet.started(),
            )
        }

        viewModelScope.launch {
            try {
                val writes = buildList {
                    if (prevMin != minQuota.toString()) add(KEY_CHECKIN_MIN to minQuota.toString())
                    if (prevMax != maxQuota.toString()) add(KEY_CHECKIN_MAX to maxQuota.toString())
                }
                apis.optionApi.updateOptionsInOrder(writes)
                _state.update { it.copy(sheet = it.sheet.succeeded()) }
                emitMessage("已更新签到奖励额度范围")
            } catch (e: CancellationException) {
                throw e
            } catch (e: PartialSaveException) {
                // 服务端已保存了其中一个：不能整体还原，重新读取权威值显示。
                load(showSkeleton = false)
                _state.update { it.copy(sheet = it.sheet.failed(e.describe(::checkinKeyLabel))) }
            } catch (e: Exception) {
                revertOption(KEY_CHECKIN_MIN, prevMin)
                revertOption(KEY_CHECKIN_MAX, prevMax)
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

    fun clearSheetError() {
        _state.update { it.copy(sheet = it.sheet.clearedError()) }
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
