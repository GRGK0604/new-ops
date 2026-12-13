package com.newapi.ops.data

import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

@Serializable
data class SystemOption(
    val key: String = "",
    val value: String = "",
)

@Serializable
data class UpdateOptionRequest(
    val key: String,
    val value: String,
)

class OptionApi(private val client: ApiClient) {
    suspend fun getOptions(): List<SystemOption> =
        client.get<List<SystemOption>?>("/api/option/").orEmpty()

    suspend fun getOptionsMap(): Map<String, String> =
        getOptions().associate { it.key to it.value }

    suspend fun updateOption(key: String, value: String) {
        client.put<UpdateOptionRequest, Unit>(
            path = "/api/option/",
            body = UpdateOptionRequest(key = key, value = value),
        )
    }

    suspend fun updateOption(key: String, value: Boolean) {
        updateOption(key, value.toString())
    }

    /**
     * 按顺序逐个写入。第一个就失败时原样抛出；写过至少一个之后失败，抛 [PartialSaveException]，
     * 调用方应重新读取服务端的权威值，并提示「部分已保存」。
     */
    suspend fun updateOptionsInOrder(writes: List<Pair<String, String>>) {
        val saved = ArrayList<String>(writes.size)
        for ((key, value) in writes) {
            try {
                updateOption(key, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (saved.isEmpty()) throw e
                throw PartialSaveException(saved.toList(), writes.map { it.first }.drop(saved.size), e)
            }
            saved += key
        }
    }
}

/** 多键保存中途失败：[savedKeys] 已经写入服务端，[pendingKeys] 没有。 */
class PartialSaveException(
    val savedKeys: List<String>,
    val pendingKeys: List<String>,
    override val cause: Exception,
) : Exception(cause.message, cause) {
    fun describe(labelOf: (String) -> String = { it }): String = buildString {
        append("部分已保存：")
        append(savedKeys.joinToString("、", transform = labelOf))
        append(" 已写入，")
        append(pendingKeys.joinToString("、", transform = labelOf))
        append(" 未保存")
        cause.message?.let(::shortenServerMessage)?.takeIf { it.isNotBlank() }
            ?.let { append("（").append(it).append("）") }
    }
}
