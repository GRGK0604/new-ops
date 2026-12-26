package com.newapi.ops.data

import com.newapi.ops.util.runSuspendCatching
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

data class GroupInfo(
    val name: String,
    val ratio: Double? = null,
    val desc: String = "",
    val usable: Boolean = false,
)

@Serializable
private data class SelfGroupEntry(
    val ratio: JsonElement? = null,
    val desc: String = "",
)

class GroupApi(
    private val client: ApiClient,
    private val optionApi: OptionApi,
    private val json: Json = client.json,
) {
    private suspend fun getGroupNames(): List<String> =
        client.get<List<String>?>("/api/group/").orEmpty()

    /** 渠道和用户页只需要分组列表，完整配置不可用时仍可回退。 */
    suspend fun getGroups(isRoot: Boolean): List<GroupInfo> {
        if (isRoot) {
            val fromOptions = runSuspendCatching { getGroupsForEditing() }.getOrNull()
            if (fromOptions != null && fromOptions.isNotEmpty()) {
                return fromOptions
            }
        }
        val names = getGroupNames()
        val selfGroups = runSuspendCatching {
            client.get<Map<String, SelfGroupEntry>?>("/api/user/self/groups").orEmpty()
        }.getOrDefault(emptyMap())
        val allNames = sortGroupNames(names + selfGroups.keys.filter { it != "auto" })
        return allNames.map { name ->
            val selfEntry = selfGroups[name]
            GroupInfo(
                name = name,
                ratio = selfEntry?.ratio?.jsonPrimitive?.doubleOrNull,
                desc = selfEntry?.desc.orEmpty(),
                usable = selfEntry != null,
            )
        }
    }

    suspend fun createGroup(
        name: String,
        ratio: Double,
        desc: String = "",
        usable: Boolean = false,
    ): GroupInfo {
        if (!ratio.isFinite() || ratio < 0.0) throw ApiException("分组倍率必须为有限非负数")
        val tables = readTables()
        if (name in tables.ratios || name in tables.usable) throw ApiException("分组「$name」已存在")
        val writes = ArrayList<Pair<String, String>>(2)
        writes += KEY_GROUP_RATIO to json.encodeToString(tables.ratios + (name to ratio))
        if (usable) {
            writes += KEY_USER_USABLE_GROUPS to json.encodeToString(tables.usable + (name to desc.ifBlank { name }))
        }
        optionApi.updateOptionsInOrder(writes)
        return GroupInfo(name = name, ratio = ratio, desc = desc, usable = usable)
    }

    suspend fun updateGroup(
        name: String,
        ratio: Double,
        desc: String,
        usable: Boolean,
    ): GroupInfo {
        if (!ratio.isFinite() || ratio < 0.0) throw ApiException("分组倍率必须为有限非负数")
        val tables = readTables()
        if (name !in tables.ratios) throw ApiException("分组倍率缺失，请刷新后重试")
        val writes = ArrayList<Pair<String, String>>(2)
        if (tables.ratios[name] != ratio) {
            writes += KEY_GROUP_RATIO to json.encodeToString(tables.ratios + (name to ratio))
        }
        val prevUsable = name in tables.usable
        val prevDesc = tables.usable[name].orEmpty()
        val nextDesc = desc.ifBlank { name }
        if (prevUsable != usable || (usable && prevDesc != nextDesc)) {
            val nextUsable = if (usable) tables.usable + (name to nextDesc) else tables.usable - name
            writes += KEY_USER_USABLE_GROUPS to json.encodeToString(nextUsable)
        }
        optionApi.updateOptionsInOrder(writes)
        return GroupInfo(
            name = name,
            ratio = ratio,
            desc = if (usable) nextDesc else "",
            usable = usable,
        )
    }

    suspend fun deleteGroup(name: String) {
        if (name == "default") throw ApiException("default 是兜底分组，不能删除")
        val tables = readTables()
        val writes = ArrayList<Pair<String, String>>(2)
        if (name in tables.ratios) {
            writes += KEY_GROUP_RATIO to json.encodeToString(tables.ratios - name)
        }
        if (name in tables.usable) {
            writes += KEY_USER_USABLE_GROUPS to json.encodeToString(tables.usable - name)
        }
        optionApi.updateOptionsInOrder(writes)
    }

    private class GroupTables(
        val ratios: Map<String, Double>,
        val usable: Map<String, String>,
    )

    /** 一次读取两张表并严格解码，再开始写：任何一张无法解析都不写。 */
    private suspend fun readTables(): GroupTables {
        val options = optionApi.getOptionsMap()
        return GroupTables(
            ratios = parseRatioMap(options[KEY_GROUP_RATIO]),
            usable = parseUsableMap(options[KEY_USER_USABLE_GROUPS]),
        )
    }

    /** 管理页只能用完整的两张配置表初始化编辑器，不能用当前用户的可见范围代替。 */
    internal suspend fun getGroupsForEditing(): List<GroupInfo> {
        val tables = readTables()
        val ratioMap = tables.ratios
        val usableMap = tables.usable
        val allNames = sortGroupNames((ratioMap.keys + usableMap.keys).toList())
        return allNames.map { name ->
            GroupInfo(
                name = name,
                ratio = ratioMap[name],
                desc = usableMap[name].orEmpty(),
                usable = name in usableMap,
            )
        }
    }

    private fun parseRatioMap(raw: String?): Map<String, Double> {
        if (raw.isNullOrBlank()) throw ApiException("未获取到分组倍率配置，请刷新重试")
        return try {
            json.decodeFromString<Map<String, Double>>(raw)
        } catch (_: Exception) {
            throw ApiException("分组倍率配置格式异常，已中止保存")
        }
    }

    private fun parseUsableMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) throw ApiException("未获取到用户可选分组配置，请刷新重试")
        return try {
            json.decodeFromString<Map<String, String>>(raw)
        } catch (_: Exception) {
            throw ApiException("用户可选分组配置格式异常，已中止保存")
        }
    }

    private fun sortGroupNames(names: List<String>): List<String> {
        val unique = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return unique.sortedWith(compareBy<String> { it != "default" }.thenBy { it })
    }

    companion object {
        const val KEY_GROUP_RATIO = "GroupRatio"
        const val KEY_USER_USABLE_GROUPS = "UserUsableGroups"

        fun optionLabel(key: String): String = when (key) {
            KEY_GROUP_RATIO -> "分组倍率"
            KEY_USER_USABLE_GROUPS -> "用户可选分组"
            else -> key
        }
    }
}
