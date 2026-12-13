package com.newapi.ops.ui.common

/**
 * 表单弹层的提交状态，由宿主 ViewModel 持有（唯一写入方）。弹层只读它：
 * 是否在提交、服务端错误，以及「提交成功、该收起了」的信号 [closeSeq]（每次成功递增）。
 * ViewModel 不再接收界面传来的回调，弹层重建（配置变更）后也能拿到同一份状态。
 */
data class SheetSubmitState(
    val isSubmitting: Boolean = false,
    val error: String? = null,
    val closeSeq: Long = 0L,
) {
    fun started(): SheetSubmitState = copy(isSubmitting = true, error = null)

    fun failed(message: String): SheetSubmitState = copy(isSubmitting = false, error = message)

    fun succeeded(): SheetSubmitState = copy(isSubmitting = false, error = null, closeSeq = closeSeq + 1)

    /** 只清错误，不动提交中的状态。用于输入变化、弹层重新打开。 */
    fun clearedError(): SheetSubmitState = if (error == null) this else copy(error = null)

    /** 没有在途提交时也结束「提交中」（例如请求被别的原因终止）。 */
    fun idle(): SheetSubmitState = copy(isSubmitting = false)
}
