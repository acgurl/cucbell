package com.acgurl.cucbell.update

/**
 * 版本号比较：只比较数字段（如 1.6.10 > 1.6.6），忽略 `v` 前缀与 `-beta` 等后缀。
 * GitHub Release 只提供 tag，因此不能依赖 versionCode 判断是否需要更新。
 */
object AppVersion {

    fun normalize(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").trim()

    fun isNewer(candidate: String, current: String): Boolean =
        compare(candidate, current) > 0

    fun compare(left: String, right: String): Int {
        val leftParts = numbers(left)
        val rightParts = numbers(right)
        val size = maxOf(leftParts.size, rightParts.size)
        for (index in 0 until size) {
            val l = leftParts.getOrElse(index) { 0 }
            val r = rightParts.getOrElse(index) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    private fun numbers(version: String): List<Int> =
        Regex("\\d+")
            .findAll(normalize(version))
            .map { it.value.toIntOrNull() ?: Int.MAX_VALUE }
            .toList()
}