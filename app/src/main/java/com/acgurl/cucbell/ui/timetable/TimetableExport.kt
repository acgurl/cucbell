package com.acgurl.cucbell.ui.timetable

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.SemesterEntity
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.util.TimetableIcs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val EXPORT_DIR = "exports"

/** 把整学期课程事件与考试写入缓存目录，返回可分享的 `.ics` 文件。 */
suspend fun writeTimetableIcs(
    context: Context,
    semester: SemesterEntity,
    events: List<ClassEventEntity>,
    exams: List<ExamItem> = emptyList(),
): File = withContext(Dispatchers.IO) {
    val dir = File(context.cacheDir, EXPORT_DIR).apply { mkdirs() }
    val safeTerm = semester.xnxqdm.replace(Regex("[^A-Za-z0-9._-]"), "_")
    val file = File(dir, "cucbell-timetable-$safeTerm.ics")
    file.writeText(TimetableIcs.build(semester, events, exams), Charsets.UTF_8)
    file
}

/** 调起系统分享面板，让用户导入日历或发给同学。 */
fun shareTimetableIcs(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/calendar"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.timetable_share_subject))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = ClipData.newRawUri("timetable", uri)
    }
    val chooser = Intent.createChooser(send, context.getString(R.string.timetable_share_chooser))
    chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(chooser)
}