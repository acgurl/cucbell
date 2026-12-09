package com.acgurl.cucbell.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 上游原始响应 DTO（v2.0 D11，对照 cuc_api 参照实现翻译）。
 * 服务端字段一律可空声明（android-native-dev 规范 §3.6 / 设计 §5.4）。
 */

/** 金智教务 .do 接口的通用外层信封：{"code":"0","msg":..,"datas":{ "<key>": {"rows":[...],"extParams":{}} }} */
@Serializable
data class BkjwEnvelope<T>(
    val code: String? = null,
    val msg: String? = null,
    val datas: Map<String, BkjwData<T>>? = null,
    @SerialName("loginURL") val loginUrl: String? = null,
)

@Serializable
data class BkjwData<T>(
    val rows: List<T>? = null,
    val totalSize: Int? = null,
    val extParams: BkjwExtParams? = null,
)

@Serializable
data class BkjwExtParams(
    val code: Int? = null,
    val msg: String? = null,
)

/** dqxnxq / xnxqcx：学期行 */
@Serializable
data class RawTermRow(
    val DM: String? = null,
    val MC: String? = null,
    @SerialName("XNDM") val xnDm: String? = null,
    @SerialName("XQDM") val xqDm: String? = null,
)

/** dqzc：教学周行 */
@Serializable
data class RawWeekRow(
    @SerialName("ZC") val zc: Int? = null,
    @SerialName("XQJ") val xqj: Int? = null,
)

/** cxxljc / cxjcs：学期配置行（termStart=学期起始日） */
@Serializable
data class RawTermConfigRow(
    @SerialName("ZZC") val totalWeeks: Int? = null,
    @SerialName("ZJXZC") val teachingWeeks: Int? = null,
    @SerialName("XQKSRQ") val termStart: String? = null,
    @SerialName("SFJJ") val morningPeriods: Int? = null,
    @SerialName("XFJJ") val afternoonPeriods: Int? = null,
    @SerialName("WSJJ") val eveningPeriods: Int? = null,
)

/** jc：节次行 */
@Serializable
data class RawPeriodRow(
    @SerialName("DM") val dm: Int? = null,
    @SerialName("MC") val mc: String? = null,
    @SerialName("MCJC") val mcJc: String? = null,
    @SerialName("KSSJ") val startTime: String? = null,
    @SerialName("JSSJ") val endTime: String? = null,
)

/** cxxszhxqkb：课表行（字段名与上游一致，归一化在 parsing 层完成） */
@Serializable
data class RawScheduleRow(
    @SerialName("KCH") val courseCode: String? = null,
    @SerialName("KXH") val sectionNumber: String? = null,
    @SerialName("KCM") val courseName: String? = null,
    @SerialName("TYXMDM_DISPLAY") val subItem: String? = null,
    @SerialName("XF") val credits: String? = null,
    @SerialName("XS") val hours: String? = null,
    @SerialName("SKXQ") val weekday: Int? = null,
    @SerialName("KSJC") val startPeriod: Int? = null,
    @SerialName("JSJC") val endPeriod: Int? = null,
    @SerialName("SKZC") val weekBits: String? = null,
    @SerialName("ZCMC") val weekText: String? = null,
    @SerialName("JASMC") val location: String? = null,
    @SerialName("XXXQDM_DISPLAY") val campus: String? = null,
    @SerialName("JXLDM_DISPLAY") val building: String? = null,
    @SerialName("SKJS") val teachers: String? = null,
    @SerialName("SKBJ") val classes: String? = null,
    @SerialName("KCLBDM_DISPLAY") val category: String? = null,
    @SerialName("KCXZDM_DISPLAY") val nature: String? = null,
    @SerialName("ISTK") val adjusted: Int? = null,
    @SerialName("SFZFXB") val minor: String? = null,
    @SerialName("JXBID") val teachingClassId: String? = null,
    @SerialName("XNXQDM") val term: String? = null,
)

/** xsdkkc：调停补行 */
@Serializable
data class RawAdjustRow(
    @SerialName("WID") val wid: String? = null,
    @SerialName("KCH") val courseCode: String? = null,
    @SerialName("KCM") val courseName: String? = null,
    @SerialName("KXH") val sectionNumber: String? = null,
    @SerialName("JXBID") val teachingClassId: String? = null,
    @SerialName("TKLXDM") val typeDm: String? = null,
    @SerialName("SQSJ") val appliedAt: String? = null,
    // from
    @SerialName("SKXQ") val fromWeekday: Int? = null,
    @SerialName("SKZC") val fromWeekBits: String? = null,
    @SerialName("ZCMC") val fromWeekText: String? = null,
    @SerialName("KSJC") val fromStartPeriod: Int? = null,
    @SerialName("JSJC") val fromEndPeriod: Int? = null,
    @SerialName("JASMC") val fromLocation: String? = null,
    @SerialName("YSKJS") val fromTeachers: String? = null,
    // to
    @SerialName("XSKXQ") val toWeekday: Int? = null,
    @SerialName("XSKZC") val toWeekBits: String? = null,
    @SerialName("XZCMC") val toWeekText: String? = null,
    @SerialName("XKSJC") val toStartPeriod: Int? = null,
    @SerialName("XJSJC") val toEndPeriod: Int? = null,
    @SerialName("XJASMC") val toLocation: String? = null,
    @SerialName("XSKJS") val toTeachers: String? = null,
)

/** cxxsjbxx：学籍档案行 */
@Serializable
data class RawProfileRow(
    @SerialName("XH") val studentId: String? = null,
    @SerialName("XM") val name: String? = null,
    @SerialName("YXDM_DISPLAY") val collegeCode: String? = null,
    @SerialName("YXMC") val college: String? = null,
    @SerialName("ZYDM_DISPLAY") val majorCode: String? = null,
    @SerialName("ZYMC") val major: String? = null,
    @SerialName("BJDM_DISPLAY") val classCode: String? = null,
    @SerialName("BJMC") val className: String? = null,
)

/**
 * xjxxbg 学籍基本信息行。
 *
 * 上游约 260 个字段，此处只声明白名单内的必要字段；
 * 身份证号、联系方式等敏感字段不声明、不解析、不落盘。
 */
@Serializable
data class RawStudentStatusRow(
    @SerialName("XH") val studentId: String? = null,
    @SerialName("XM") val name: String? = null,
    @SerialName("YXDM_DISPLAY") val collegeDisplay: String? = null,
    @SerialName("TGYXDM_DISPLAY") val collegeDisplayAlt: String? = null,
    @SerialName("YXMC") val college: String? = null,
    @SerialName("ZYDM_DISPLAY") val majorDisplay: String? = null,
    @SerialName("NDZYMC") val majorDisplayAlt: String? = null,
    @SerialName("ZYMC") val major: String? = null,
    @SerialName("BJDM_DISPLAY") val classDisplay: String? = null,
    @SerialName("BJMC") val className: String? = null,
    @SerialName("XZNJ_DISPLAY") val gradeDisplay: String? = null,
    @SerialName("RXNJ_DISPLAY") val enrollGradeDisplay: String? = null,
    @SerialName("PYCC_DISPLAY") val levelDisplay: String? = null,
    @SerialName("RXRQ") val enrollDate: String? = null,
    @SerialName("YJBYRQ") val expectedGraduationDate: String? = null,
    @SerialName("XSDQ_DISPLAY") val campusDisplay: String? = null,
    @SerialName("ZZMM_DISPLAY") val politicalStatusDisplay: String? = null,
)

/** 畅课 /api/todos 的原始待办行 */
@Serializable
data class RawLmsTodo(
    val id: Long? = null,
    @SerialName("course_id") val courseId: Long? = null,
    @SerialName("course_name") val courseName: String? = null,
    @SerialName("course_code") val courseCode: String? = null,
    val title: String? = null,
    val type: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    @SerialName("is_locked") val isLocked: Boolean? = null,
)

@Serializable
data class RawLmsTodosResponse(
    @SerialName("todo_list") val todoList: List<RawLmsTodo>? = null,
)

/** 畅课活动附件元数据 */
@Serializable
data class RawLmsUpload(
    val id: Long? = null,
    @SerialName("reference_id") val referenceId: Long? = null,
    val name: String? = null,
    val size: Long? = null,
    val type: String? = null,
    @SerialName("allow_download") val allowDownload: Boolean? = null,
)

/** 畅课活动内嵌 data 字段 */
@Serializable
data class RawLmsActivityData(
    val description: String? = null,
    @SerialName("homework_type") val homeworkType: String? = null,
    @SerialName("score_percentage") val scorePercentage: JsonPrimitive? = null,
    @SerialName("submit_times") val submitTimes: Int? = null,
)

/** 畅课 /api/activities/{id} 与 /api/courses/{id}/activities 原始活动对象 */
@Serializable
data class RawLmsActivity(
    val id: Long? = null,
    @SerialName("course_id") val courseId: Long? = null,
    val title: String? = null,
    val type: String? = null,
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    val deadline: String? = null,
    @SerialName("is_closed") val isClosed: Boolean? = null,
    @SerialName("score_percentage") val scorePercentage: JsonPrimitive? = null,
    @SerialName("score_published") val scorePublished: Boolean? = null,
    @SerialName("completion_criterion") val completionCriterion: String? = null,
    @SerialName("submit_by_group") val submitByGroup: Boolean? = null,
    @SerialName("user_submit_count") val userSubmitCount: Int? = null,
    @SerialName("submit_times") val submitTimes: Int? = null,
    val uploads: List<RawLmsUpload>? = null,
    val data: RawLmsActivityData? = null,
)

@Serializable
data class RawLmsActivitiesResponse(
    val activities: List<RawLmsActivity>? = null,
)

/** 畅课 /api/courses/{id}/exams 原始考试对象 */
@Serializable
data class RawLmsExam(
    val id: Long? = null,
    val title: String? = null,
    val type: String? = null,
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    @SerialName("is_started") val isStarted: Boolean? = null,
    @SerialName("is_closed") val isClosed: Boolean? = null,
    @SerialName("score_percentage") val scorePercentage: JsonPrimitive? = null,
    val description: String? = null,
)

@Serializable
data class RawLmsExamsResponse(
    val exams: List<RawLmsExam>? = null,
)

/** 畅课 /api/my-courses 的课程学期子对象 */
@Serializable
data class RawLmsSemesterRef(
    val id: Long? = null,
    val code: String? = null,
    val name: String? = null,
    @SerialName("real_name") val realName: String? = null,
    @SerialName("academic_year_id") val academicYearId: Long? = null,
    @SerialName("is_active") val isActive: Boolean? = null,
)

/** 畅课课程对象（/api/my-courses 与 /api/courses/{id}） */
@Serializable
data class RawLmsCourse(
    val id: Long? = null,
    val name: String? = null,
    @SerialName("course_code") val courseCode: String? = null,
    val credit: JsonPrimitive? = null,
    @SerialName("course_type") val courseType: JsonPrimitive? = null,
    val compulsory: Boolean? = null,
    val department: JsonObject? = null,
    val instructors: List<JsonObject>? = null,
    val semester: RawLmsSemesterRef? = null,
    @SerialName("academic_year") val academicYear: RawLmsSemesterRef? = null,
    @SerialName("course_attributes") val courseAttributes: JsonObject? = null,
    @SerialName("study_completeness") val studyCompleteness: JsonPrimitive? = null,
    @SerialName("start_date") val startDate: String? = null,
    @SerialName("end_date") val endDate: String? = null,
    val url: String? = null,
)

@Serializable
data class RawLmsCoursesResponse(
    val courses: List<RawLmsCourse>? = null,
    val total: JsonPrimitive? = null,
    val page: JsonPrimitive? = null,
    @SerialName("page_size") val pageSize: JsonPrimitive? = null,
)

@Serializable
data class RawLmsSemestersResponse(
    val semesters: List<RawLmsSemesterRef>? = null,
)

/** 畅课 /api/courses/{id}/bulletins 的课程公告 */
@Serializable
data class RawLmsBulletin(
    val id: Long? = null,
    val title: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    val content: String? = null,
    val uploads: List<RawLmsUpload>? = null,
)

@Serializable
data class RawLmsBulletinsResponse(
    val bulletins: List<RawLmsBulletin>? = null,
)

/** 畅课 /api/courses/{id}/modules 的章节 */
@Serializable
data class RawLmsSyllabus(
    val id: Long? = null,
    val summary: String? = null,
    @SerialName("teaching_type") val teachingType: String? = null,
    @SerialName("teaching_week") val teachingWeek: JsonPrimitive? = null,
)

@Serializable
data class RawLmsModule(
    val id: Long? = null,
    val name: String? = null,
    val sort: JsonPrimitive? = null,
    @SerialName("is_hidden") val isHidden: Boolean? = null,
    val syllabuses: List<RawLmsSyllabus>? = null,
)

@Serializable
data class RawLmsModulesResponse(
    val modules: List<RawLmsModule>? = null,
)

/** 畅课 /api/course/{id}/score 的课程总分 */
@Serializable
data class RawLmsScore(
    val id: Long? = null,
    @SerialName("total_score") val totalScore: JsonPrimitive? = null,
    val bonus: JsonPrimitive? = null,
    val published: Boolean? = null,
)

/** 畅课 /api/courses/{id}/score-items 的成绩项 */
@Serializable
data class RawLmsScoreItem(
    val id: Long? = null,
    val name: String? = null,
    val type: String? = null,
    val percentage: JsonPrimitive? = null,
    val scored: Boolean? = null,
    @SerialName("is_in_progress") val isInProgress: Boolean? = null,
    val weight: JsonPrimitive? = null,
)

@Serializable
data class RawLmsScoreItemsResponse(
    val items: List<RawLmsScoreItem>? = null,
)

@Serializable
data class RawLmsScoreGroup(
    val id: Long? = null,
    val name: String? = null,
    val percentage: JsonPrimitive? = null,
    val items: List<RawLmsScoreItem>? = null,
)

@Serializable
data class RawLmsScoreGroupsResponse(
    val items: List<RawLmsScoreGroup>? = null,
)

/** 畅课 /api/course/{id}/online-video-completeness/score 的视频完成度 */
@Serializable
data class RawLmsVideoScore(
    @SerialName("complete_rate") val completeRate: JsonPrimitive? = null,
    val score: JsonPrimitive? = null,
)

/** xswpkc：未排时间/地点课程行 */
@Serializable
data class RawUnscheduledCourseRow(
    @SerialName("KCH") val courseCode: String? = null,
    @SerialName("KCM") val courseName: String? = null,
    @SerialName("KXH") val sectionNumber: String? = null,
    @SerialName("XF") val credits: JsonPrimitive? = null,
    @SerialName("XS") val hours: JsonPrimitive? = null,
    @SerialName("SKZC") val weekBits: String? = null,
    @SerialName("SKJS") val teachers: String? = null,
    @SerialName("JXBID") val teachingClassId: String? = null,
)

/** cxxsksap：已排考课程行 */
@Serializable
data class RawExamRow(
    @SerialName("KSMC") val examName: String? = null,
    @SerialName("KCH") val courseCode: String? = null,
    @SerialName("KCM") val courseName: String? = null,
    @SerialName("KSLXDM_DISPLAY") val examType: String? = null,
    @SerialName("KSRQ") val examDate: String? = null,
    @SerialName("KSSJMS") val examTimeDesc: String? = null,
    @SerialName("JASMC") val room: String? = null,
    @SerialName("ZWH") val seatNumber: JsonPrimitive? = null,
    @SerialName("ZJJSXM") val invigilator: String? = null,
    @SerialName("TSYYDM_DISPLAY") val specialReason: String? = null,
)

/** cxwapdksrw：未安排考试任务行 */
@Serializable
data class RawUnscheduledExamRow(
    @SerialName("KCH") val courseCode: String? = null,
    @SerialName("KCM") val courseName: String? = null,
    @SerialName("SKJS") val teachers: String? = null,
    @SerialName("ZJJSXM") val invigilator: String? = null,
    @SerialName("KSMC") val examName: String? = null,
    @SerialName("XF") val credits: JsonPrimitive? = null,
)

/** cxwapdksrwtj：考试安排汇总行 */
@Serializable
data class RawExamSummaryRow(
    @SerialName("KSMC") val examName: String? = null,
    @SerialName("YAPKSKC") val scheduledCount: JsonPrimitive? = null,
    @SerialName("WAPKSKC") val unscheduledCount: JsonPrimitive? = null,
)

/** xscjcx：学生成绩行（混合字段用 JsonPrimitive? 兼容数字与文本） */
@Serializable
data class RawGradeRow(
    @SerialName("XNXQDM") val termCode: String? = null,
    @SerialName("KCH") val courseCode: String? = null,
    @SerialName("KCM") val courseName: String? = null,
    @SerialName("KXH") val sectionNumber: String? = null,
    @SerialName("ZCJ") val score: JsonPrimitive? = null,
    @SerialName("XFJD") val gradePoint: JsonPrimitive? = null,
    @SerialName("XF") val credits: JsonPrimitive? = null,
    @SerialName("XS") val hours: JsonPrimitive? = null,
    @SerialName("KCLBDM_DISPLAY") val categoryDisplay: String? = null,
    @SerialName("KCLBDM") val categoryCode: String? = null,
    @SerialName("KCXZDM_DISPLAY") val natureDisplay: String? = null,
    @SerialName("KCXZDM") val natureCode: String? = null,
    @SerialName("SJKSRQ") val examDate: String? = null,
    @SerialName("SFYX") val validFlag: JsonPrimitive? = null,
    @SerialName("SFJG") val passedFlag: JsonPrimitive? = null,
)

/** cxxsscfa：学生培养方案概览行 */
@Serializable
data class RawProgramRow(
    @SerialName("XH") val studentId: String? = null,
    @SerialName("PYFADM") val programCode: String? = null,
    @SerialName("PYFAMC") val programName: String? = null,
    @SerialName("SCLBDM") val categoryCode: String? = null,
    @SerialName("BYNJDM") val gradGradeCode: String? = null,
    @SerialName("YQXF") val requiredCredits: JsonPrimitive? = null,
    @SerialName("WCXF") val completedCredits: JsonPrimitive? = null,
    @SerialName("XKXF") val selectedCredits: JsonPrimitive? = null,
)

/** cxscfakz：培养方案课组进度行 */
@Serializable
data class RawProgramGroupRow(
    @SerialName("KZH") val groupId: String? = null,
    @SerialName("KZM") val groupName: String? = null,
    @SerialName("KZLXDM") val groupTypeCode: String? = null,
    @SerialName("KZLXDM_DISPLAY") val groupTypeDisplay: String? = null,
    @SerialName("KCLBDM_DISPLAY") val courseCategoryDisplay: String? = null,
    @SerialName("YQXF") val requiredCredits: JsonPrimitive? = null,
    @SerialName("WCXF") val completedCredits: JsonPrimitive? = null,
    @SerialName("XKXF") val selectedCredits: JsonPrimitive? = null,
    @SerialName("SFTG") val passedFlag: JsonPrimitive? = null,
)

/** cxfakzyxxfgj：已选学分统计行 */
@Serializable
data class RawGroupSelectedCreditRow(
    @SerialName("XKXF") val selectedCredits: JsonPrimitive? = null,
)

/** kzkccx：培养方案课组内课程清单行 */
@Serializable
data class RawProgramCourseRow(
    @SerialName("KCH") val courseCode: String? = null,
    @SerialName("KCM") val courseName: String? = null,
    @SerialName("XF") val credits: JsonPrimitive? = null,
    @SerialName("XS") val hours: JsonPrimitive? = null,
    @SerialName("KCXZDM_DISPLAY") val natureDisplay: String? = null,
    @SerialName("KZM") val groupName: String? = null,
    @SerialName("KZH") val groupId: String? = null,
    @SerialName("XNXQ") val termCode: String? = null,
    @SerialName("XNXQ_DISPLAY") val termDisplay: String? = null,
    @SerialName("KKDWDM_DISPLAY") val departmentDisplay: String? = null,
)

/* ── 校内邮箱（Coremail JS6，只读） ── */

/** mbox:getAllFolders 的单个文件夹（id/parent/system/counts 均为上游可空字段） */
@Serializable
data class RawMailFolder(
    val id: JsonPrimitive? = null,
    val name: String? = null,
    val parent: JsonPrimitive? = null,
    val flags: RawMailFolderFlags? = null,
    val stats: RawMailFolderStats? = null,
)

@Serializable
data class RawMailFolderFlags(
    val system: JsonPrimitive? = null,
)

@Serializable
data class RawMailFolderStats(
    @SerialName("messageCount") val messageCount: JsonPrimitive? = null,
    @SerialName("unreadMessageCount") val unreadMessageCount: JsonPrimitive? = null,
    @SerialName("messageSize") val messageSize: JsonPrimitive? = null,
)

/** mbox:listMessages 的邮件摘要（from/to/日期保留 JsonElement，兼容字符串、对象与数组） */
@Serializable
data class RawMailMessage(
    val id: JsonPrimitive? = null,
    val fid: JsonPrimitive? = null,
    val subject: JsonPrimitive? = null,
    val from: JsonElement? = null,
    val to: JsonElement? = null,
    @SerialName("sentDate") val sentDate: JsonElement? = null,
    @SerialName("receivedDate") val receivedDate: JsonElement? = null,
    val flags: RawMailMessageFlags? = null,
    val priority: JsonPrimitive? = null,
    val size: JsonPrimitive? = null,
)

@Serializable
data class RawMailMessageFlags(
    val read: JsonPrimitive? = null,
    val attached: JsonPrimitive? = null,
    @SerialName("inlineAttached") val inlineAttached: JsonPrimitive? = null,
    val flagged: JsonPrimitive? = null,
)

/** mbox:readMessage 的邮件详情（正文与附件在归一化层逐项容错） */
@Serializable
data class RawMailDetail(
    val id: JsonPrimitive? = null,
    val fid: JsonPrimitive? = null,
    val subject: JsonPrimitive? = null,
    val from: JsonElement? = null,
    val to: JsonElement? = null,
    val cc: JsonElement? = null,
    @SerialName("sentDate") val sentDate: JsonElement? = null,
    @SerialName("receivedDate") val receivedDate: JsonElement? = null,
    val priority: JsonPrimitive? = null,
    val text: JsonElement? = null,
    val html: JsonElement? = null,
    val attachments: JsonElement? = null,
)

@Serializable
data class RawMailAttachment(
    val id: JsonPrimitive? = null,
    val filename: String? = null,
    val name: String? = null,
    @SerialName("contentType") val contentType: String? = null,
    @SerialName("estimateSize") val estimateSize: JsonPrimitive? = null,
    @SerialName("contentLength") val contentLength: JsonPrimitive? = null,
    val inlined: JsonPrimitive? = null,
)
