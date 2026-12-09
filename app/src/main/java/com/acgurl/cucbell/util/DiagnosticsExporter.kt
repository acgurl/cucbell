package com.acgurl.cucbell.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.acgurl.cucbell.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 诊断包写出与分享：文件落在与课表 ICS 相同的 `cache/exports` 目录，
 * 只通过系统分享面板交给用户自己选的目标，App 不向任何服务器发送。
 */
object DiagnosticsExporter {

    private const val EXPORT_DIR = "exports"
    private const val FILE_NAME = "cucbell-diagnostics.txt"

    suspend fun write(context: Context, report: String): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, EXPORT_DIR).apply { mkdirs() }
        val file = File(dir, FILE_NAME)
        file.writeText(report, Charsets.UTF_8)
        file
    }

    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.reminder_diagnostics_share))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("diagnostics", uri)
        }
        val chooser = Intent.createChooser(send, context.getString(R.string.reminder_diagnostics_share))
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(chooser)
    }
}
