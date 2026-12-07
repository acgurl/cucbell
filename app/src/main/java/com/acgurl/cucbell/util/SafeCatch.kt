package com.acgurl.cucbell.util

import kotlinx.coroutines.CancellationException

/**
 * `runCatching` 的协程安全版本。
 *
 * 结构化并发要求取消异常继续向上传播；而 `runCatching` 会把
 * [CancellationException] 一并吞掉，导致「页面切走 / 任务被取消」被误判为业务失败。
 * 网络、解析等可能被取消的挂起块统一走这里。
 */
suspend inline fun <T> catchingNonCancellation(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        Result.failure(error)
    }