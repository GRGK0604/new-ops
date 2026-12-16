package com.newapi.ops.ui.admin.pricing

/**
 * 定价页真正用到的三项服务端操作。ViewModel 只依赖这三个 suspend 函数，
 * 具体 API 由 [ModelPricingViewModel.factory] 组装；测试里换成可控实现即可复现时序。
 */
data class PricingOperations(
    val getOptionsMap: suspend () -> Map<String, String>,
    val getEnabledModels: suspend () -> List<String>,
    val updateOptionsInOrder: suspend (List<Pair<String, String>>) -> Unit,
)
