package com.newapi.ops.ui.admin.pricing

import kotlinx.serialization.json.Json

/** 一个价格选项键（整张 JSON 表）的解码结果：缺失、有效、损坏三种情况分开。 */
sealed interface PriceOptionDecode {
    data object Missing : PriceOptionDecode
    data class Valid(val map: Map<String, Double>) : PriceOptionDecode
    data object Corrupt : PriceOptionDecode
}

fun decodePriceOption(json: Json, raw: String?): PriceOptionDecode {
    if (raw.isNullOrBlank()) return PriceOptionDecode.Missing
    return try {
        PriceOptionDecode.Valid(json.decodeFromString<Map<String, Double>>(raw))
    } catch (_: Exception) {
        PriceOptionDecode.Corrupt
    }
}

/**
 * 三张价格表。[corruptKeys] 非空时只能用于展示，不能拿来合并后整表写回，
 * 否则会用空表覆盖服务端那份无法解析的配置。
 */
data class PricingTables(
    val ratios: Map<String, Double> = emptyMap(),
    val completions: Map<String, Double> = emptyMap(),
    val prices: Map<String, Double> = emptyMap(),
    val corruptKeys: List<String> = emptyList(),
) {
    fun mapFor(key: String): Map<String, Double> = when (key) {
        PricingKeys.MODEL_RATIO -> ratios
        PricingKeys.COMPLETION_RATIO -> completions
        PricingKeys.MODEL_PRICE -> prices
        else -> emptyMap()
    }
}

object PricingKeys {
    const val MODEL_RATIO = "ModelRatio"
    const val COMPLETION_RATIO = "CompletionRatio"
    const val MODEL_PRICE = "ModelPrice"

    // 先补齐目标计费配置，再移除原价。重读后重试时跳过已经成功的表。
    fun writes(json: Json, before: PricingTables, after: PricingTables, perCall: Boolean): List<Pair<String, String>> {
        val order = if (perCall) listOf(MODEL_PRICE, MODEL_RATIO, COMPLETION_RATIO)
            else listOf(COMPLETION_RATIO, MODEL_RATIO, MODEL_PRICE)
        return order.filter { before.mapFor(it) != after.mapFor(it) }
            .map { it to json.encodeToString<Map<String, Double>>(after.mapFor(it).toSortedMap()) }
    }
}

fun decodePricingTables(json: Json, options: Map<String, String>): PricingTables {
    val corrupt = ArrayList<String>(0)
    fun decode(key: String): Map<String, Double> = when (val d = decodePriceOption(json, options[key])) {
        PriceOptionDecode.Missing -> emptyMap()
        is PriceOptionDecode.Valid -> d.map
        PriceOptionDecode.Corrupt -> {
            corrupt += key
            emptyMap()
        }
    }
    return PricingTables(
        ratios = decode(PricingKeys.MODEL_RATIO),
        completions = decode(PricingKeys.COMPLETION_RATIO),
        prices = decode(PricingKeys.MODEL_PRICE),
        corruptKeys = corrupt,
    )
}

fun corruptPricingMessage(keys: List<String>): String =
    "价格配置 ${keys.joinToString("、")} 格式异常，无法解析，已禁止保存定价"

/** 只在 [base]（保存前刚读到的最新表）上改动 [name] 这一个模型，其余模型原样保留。 */
fun mergeModelPricing(
    base: PricingTables,
    name: String,
    perCall: Boolean,
    modelRatio: Double?,
    completionRatio: Double?,
    modelPrice: Double?,
): PricingTables {
    val ratios = base.ratios.toMutableMap()
    val completions = base.completions.toMutableMap()
    val prices = base.prices.toMutableMap()
    if (perCall) {
        prices[name] = requireNotNull(modelPrice)
        ratios.remove(name)
        completions.remove(name)
    } else {
        ratios[name] = requireNotNull(modelRatio)
        if (completionRatio != null) completions[name] = completionRatio else completions.remove(name)
        prices.remove(name)
    }
    return base.copy(ratios = ratios, completions = completions, prices = prices)
}
