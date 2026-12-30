package com.newapi.ops.ui.tokens

private val IPV4_OCTET = Regex("0|[1-9][0-9]{0,2}")
private val IPV6_GROUP = Regex("[0-9a-fA-F]{1,4}")

private fun isValidIpv4(host: String): Boolean {
    val octets = host.split('.')
    return octets.size == 4 && octets.all { IPV4_OCTET.matches(it) && it.toInt() <= 255 }
}

// 只解析地址字面量，不做 DNS 查询。IPv6 末尾的点分 IPv4 占两个 16 位分组。
private fun isValidIpv6(host: String): Boolean {
    val address = if ('.' in host) {
        if (!isValidIpv4(host.substringAfterLast(':'))) return false
        host.substringBeforeLast(':') + ":0:0"
    } else {
        host
    }
    val halves = address.split("::")
    if (halves.size > 2) return false
    val groups = halves.filter { it.isNotEmpty() }.flatMap { it.split(':') }
    val validSize = if (halves.size == 2) groups.size < 8 else groups.size == 8
    return validSize && groups.all { IPV6_GROUP.matches(it) }
}

internal fun isValidIpOrCidr(entry: String): Boolean {
    val host = entry.substringBefore('/')
    if (host.length !in 2..45) return false
    val ipv6 = ':' in host
    if ('/' in entry) {
        val prefix = entry.substringAfter('/')
        val max = if (ipv6) 128 else 32
        if (prefix.length !in 1..3 || prefix.any { it !in '0'..'9' } || prefix.toInt() > max) return false
    }
    return if (ipv6) isValidIpv6(host) else isValidIpv4(host)
}
