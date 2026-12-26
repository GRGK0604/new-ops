package com.newapi.ops.ui.channels

import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.ui.common.UiAction
import com.newapi.ops.ui.common.UiMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString

/** 提示按钮对应的动作（纯数据）。 */
private sealed interface ChannelFormAction : UiAction {
    data class RestoreModels(val models: List<String>) : ChannelFormAction
}

internal class ChannelModelEditor(private val state: MutableStateFlow<ChannelFormState>) {
    private var nextMappingRowId = 1L

    fun initialRows(channel: Channel) = channel.mappingEntries.map { (from, to) ->
        MappingRow(nextMappingRowId++, from, to)
    }

    private inline fun editFormState(transform: (ChannelFormState) -> ChannelFormState) {
        state.update { applyFormEdit(it, transform) }
    }

    fun setModelInput(v: String) {
        if (v.contains(',') || v.contains('，')) {
            editFormState { it.copy(modelInput = v) }
            addModelsFromInput()
        } else {
            editFormState { it.copy(modelInput = v) }
        }
    }

    // ---- Models ----

    fun addModelsFromInput() {
        editFormState { st ->
            val parsed = st.modelInput.split(Regex("[\\s,，]+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (parsed.isEmpty()) return@editFormState st
            val existing = st.models.toSet()
            val added = parsed.distinct().filter { it !in existing }
            st.copy(
                models = st.models + added,
                modelInput = "",
                errors = st.errors.without(ChannelFormField.Models),
                message = if (added.size < parsed.distinct().size) {
                    UiMessage(
                        text = if (added.isNotEmpty()) "新增 ${added.size} 个模型，其余已在列表中" else "该模型已在列表中",
                    )
                } else {
                    st.message
                },
            )
        }
    }

    fun removeModel(model: String) {
        editFormState { it.copy(models = it.models - model) }
    }

    fun fillDefaultModels() {
        editFormState { cur ->
            val defaults = ChannelTypes.commonModelsFor(cur.type)
            if (defaults.isEmpty()) {
                return@editFormState cur.copy(message = UiMessage(text = "该类型暂无预设默认模型，可点击获取模型"))
            }
            val existing = cur.models.toSet()
            val added = defaults.filter { it !in existing }
            cur.copy(
                models = cur.models + added,
                errors = cur.errors.without(ChannelFormField.Models),
                message = UiMessage(
                    text = if (added.isNotEmpty()) "已填入 ${added.size} 个默认模型" else "默认模型都已在列表里了",
                ),
            )
        }
    }

    fun onMessageAction(action: UiAction) {
        when (action) {
            is ChannelFormAction.RestoreModels ->
                editFormState { st -> st.copy(models = action.models, errors = st.errors.without(ChannelFormField.Models)) }
        }
    }

    fun clearModels() {
        editFormState { st ->
            val prev = st.models
            if (prev.isEmpty()) return@editFormState st
            st.copy(
                models = emptyList(),
                message = UiMessage(
                    text = "已清空 ${prev.size} 个模型",
                    actionLabel = "撤销",
                    action = ChannelFormAction.RestoreModels(prev),
                ),
            )
        }
    }

    /**
     * 「获取上游」多选弹层确认：只追加选中、属于当前候选、且还不在列表里的模型。
     * 模型列表只在这里和其他表单操作里写入，弹层只持有自己的勾选集合。
     */
    fun addPickedModels(picked: Set<String>) {
        editFormState { st ->
            val candidates = st.modelCandidates?.models ?: return@editFormState st
            val added = modelsToAdd(st.models, candidates, picked)
            if (added.isEmpty()) return@editFormState st
            st.copy(
                models = st.models + added,
                errors = st.errors.without(ChannelFormField.Models),
                message = UiMessage(text = "已加入 ${added.size} 个模型"),
            )
        }
    }

    // ---- Model Mapping Editor ----

    fun switchMappingMode(target: MappingEditMode) {
        editFormState { cur ->
            if (cur.mappingMode == target) return@editFormState cur
            if (target == MappingEditMode.Json) {
                val complete = cur.mappingRows.filter { it.from.isNotBlank() && it.to.isNotBlank() }
                val incompleteCount = cur.mappingRows.count {
                    (it.from.isNotBlank() || it.to.isNotBlank()) && !(it.from.isNotBlank() && it.to.isNotBlank())
                }
                val map = LinkedHashMap<String, String>()
                complete.forEach { map[it.from.trim()] = it.to.trim() }
                val jsonText = if (map.isNotEmpty()) PrettyChannelJson.encodeToString(map) else ""
                cur.copy(
                    mappingMode = MappingEditMode.Json,
                    mappingJson = jsonText,
                    errors = cur.errors.without(ChannelFormField.Mapping),
                    message = if (incompleteCount > 0) {
                        UiMessage(text = "$incompleteCount 条未填完整的映射未带入 JSON")
                    } else {
                        cur.message
                    },
                )
            } else {
                val raw = cur.mappingJson.trim()
                val parsed = if (raw.isEmpty()) emptyMap() else Channel.parseModelMapping(raw)
                if (parsed == null) {
                    cur.copy(
                        errors = cur.errors.with(
                            ChannelFormField.Mapping,
                            "JSON 格式有误（必须为字符串键值对象），改好后才能切回可视化",
                        ),
                        message = UiMessage(text = "JSON 格式有误，改好后才能切回可视化"),
                    )
                } else {
                    val rows = rebuildMappingRowsFromJson(
                        parsed = parsed,
                        existingRows = cur.mappingRows,
                        nextId = { nextMappingRowId++ },
                    )
                    cur.copy(
                        mappingMode = MappingEditMode.Visual,
                        mappingRows = rows,
                        errors = cur.errors.without(ChannelFormField.Mapping),
                    )
                }
            }
        }
    }

    fun addMappingRow(): Long {
        var addedId = -1L
        editFormState { st ->
            val newId = nextMappingRowId++
            addedId = newId
            st.copy(
                mappingRows = st.mappingRows + MappingRow(newId, "", ""),
                errors = st.errors.without(ChannelFormField.Mapping),
            )
        }
        return addedId
    }

    fun updateMappingFrom(rowId: Long, from: String) {
        editFormState { st ->
            st.copy(
                mappingRows = st.mappingRows.map { if (it.id == rowId) it.copy(from = from) else it },
                errors = st.errors.without(ChannelFormField.Mapping),
            )
        }
    }

    fun updateMappingTo(rowId: Long, to: String) {
        editFormState { st ->
            st.copy(
                mappingRows = st.mappingRows.map { if (it.id == rowId) it.copy(to = to) else it },
                errors = st.errors.without(ChannelFormField.Mapping),
            )
        }
    }

    fun removeMappingRow(rowId: Long) {
        editFormState { st ->
            st.copy(
                mappingRows = st.mappingRows.filterNot { it.id == rowId },
                errors = st.errors.without(ChannelFormField.Mapping),
            )
        }
    }

    fun updateMappingJson(text: String) {
        editFormState { it.copy(mappingJson = text, errors = it.errors.without(ChannelFormField.Mapping)) }
    }

    fun applyMappingTemplates() {
        editFormState { cur ->
            val templates = ChannelTypes.mappingTemplatesFor(cur.type)
            if (cur.mappingMode == MappingEditMode.Json) {
                val raw = cur.mappingJson.trim()
                val parsed = if (raw.isEmpty()) linkedMapOf() else Channel.parseModelMapping(raw)?.toMutableMap()
                if (parsed == null) {
                    return@editFormState cur.copy(message = UiMessage(text = "JSON 格式有误，先改好再填模板"))
                }
                var added = 0
                for ((k, v) in templates) {
                    if (k !in parsed) {
                        parsed[k] = v
                        added++
                    }
                }
                cur.copy(
                    mappingJson = PrettyChannelJson.encodeToString(parsed),
                    errors = cur.errors.without(ChannelFormField.Mapping),
                    message = UiMessage(
                        text = if (added > 0) "已填入 $added 条示例映射" else "示例映射已在列表中",
                    ),
                )
            } else {
                val cleaned = cur.mappingRows.filter { it.from.isNotBlank() || it.to.isNotBlank() }
                val existingFrom = cleaned.map { it.from.trim() }.toSet()
                val toAdd = templates.filter { it.first !in existingFrom }
                    .map { MappingRow(nextMappingRowId++, it.first, it.second) }
                cur.copy(
                    mappingRows = cleaned + toAdd,
                    errors = cur.errors.without(ChannelFormField.Mapping),
                    message = UiMessage(
                        text = if (toAdd.isNotEmpty()) "已填入 ${toAdd.size} 条示例映射，按需修改" else "示例映射已在列表中",
                    ),
                )
            }
        }
    }

}
