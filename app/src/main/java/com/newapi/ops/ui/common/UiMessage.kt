package com.newapi.ops.ui.common

/**
 * 一次性提示。带按钮时只携带动作标识 [action]（纯数据），由界面在用户点按后交回宿主 ViewModel 处理；
 * 状态类里不放闭包，保持结构相等。
 */
data class UiMessage(
    val text: String,
    val actionLabel: String? = null,
    val action: UiAction? = null,
    val id: Long = System.nanoTime(),
)

/** 提示按钮对应的动作。各 ViewModel 用自己的 sealed 类型实现，携带执行所需的数据。 */
interface UiAction

/** 交给界面执行的复制请求。 */
data class ClipboardCopy(
    val label: String,
    val text: String,
    val message: String,
    val sensitive: Boolean = false,
    val id: Long = System.nanoTime(),
)
