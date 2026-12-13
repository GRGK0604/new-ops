package com.newapi.ops.ui.common

/** 状态点、徽标共用的语义等级，由各领域规则映射，具体颜色由组件决定。 */
enum class StatusLevel {
    Good,
    Warn,
    Slow,
    Crit,
    Off,
    None,
}
