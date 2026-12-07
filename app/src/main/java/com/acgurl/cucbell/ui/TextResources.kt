package com.acgurl.cucbell.ui

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel

/**
 * 在 [AndroidViewModel] 中解析字符串资源。
 *
 * ViewModel 没有可直接使用的 Context，统一通过 [AndroidViewModel.getApplication] 获取。
 * 带占位符的资源（`%1$s` / `%1$d`）通过 [getString] 的格式化参数传入。
 */
internal fun AndroidViewModel.appString(@StringRes id: Int, vararg formatArgs: Any): String =
    getApplication<Application>().getString(id, *formatArgs)