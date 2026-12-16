package com.newapi.ops.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SiteStatus(
    val version: String = "",
    @SerialName("system_name") val systemName: String = "",
    @SerialName("quota_per_unit") val quotaPerUnit: Double = 500000.0,
    @SerialName("display_in_currency") val displayInCurrency: Boolean = true,
    @SerialName("quota_display_type") val quotaDisplayType: String = "USD",
    @SerialName("usd_exchange_rate") val usdExchangeRate: Double = 7.3,
    @SerialName("custom_currency_symbol") val customCurrencySymbol: String = "",
    @SerialName("custom_currency_exchange_rate") val customCurrencyExchangeRate: Double = 1.0,
    @SerialName("turnstile_check") val turnstileCheck: Boolean = false,
    @SerialName("password_login_enabled") val passwordLoginEnabled: Boolean = true,
    @SerialName("password_login_encryption_enabled") val passwordLoginEncryptionEnabled: Boolean = false,
    @SerialName("checkin_enabled") val checkinEnabled: Boolean = false,
    @SerialName("enable_data_export") val enableDataExport: Boolean = false,
    @SerialName("log_max_range_days") val logMaxRangeDays: Long = 0L,
)
