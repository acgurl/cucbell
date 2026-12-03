package com.acgurl.cucbell.sync

import com.acgurl.cucbell.data.db.AdjustmentEntity
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.CourseEntity
import com.acgurl.cucbell.data.db.PeriodEntity
import com.acgurl.cucbell.data.db.StudentProfileEntity
import com.acgurl.cucbell.parsing.Adjustment
import com.acgurl.cucbell.parsing.AdjustmentSide
import com.acgurl.cucbell.parsing.CourseGroup
import com.acgurl.cucbell.parsing.Period
import com.acgurl.cucbell.parsing.Slot
import com.acgurl.cucbell.parsing.StudentProfile
import com.acgurl.cucbell.util.Dates

/**
 * 课表展开与入库转换（纯函数、可 JVM 单测，设计 §5.1 / §11.1）。
 * 将归一化后的 slots[] + periods[] + termStart 展开为按日期排序的 class_events 流。
 */
object TimetableIngestor {

    fun expandEvents(
        termCode: String,
        termStart: String?,
        slots: List<Slot>,
        periods: List<Period>,
    ): List<ClassEventEntity> {
        val startDate = Dates.parse(termStart) ?: return emptyList()
        if (slots.isEmpty() || periods.isEmpty()) return emptyList()

        val periodMap = periods.mapNotNull { period ->
            val idx = period.index ?: return@mapNotNull null
            idx to period
        }.toMap()

        val events = mutableListOf<ClassEventEntity>()
        val seenKeys = HashSet<String>()

        for (slot in slots) {
            val weeks = slot.weeks ?: continue
            val weekday = slot.weekday?.takeIf { it in 1..7 } ?: continue
            val startPeriod = slot.startPeriod ?: continue
            val endPeriod = (slot.endPeriod ?: startPeriod).coerceAtLeast(startPeriod)
            val startTime = periodMap[startPeriod]?.start?.takeIf { it.isNotBlank() } ?: continue
            val endTime = periodMap[endPeriod]?.end?.takeIf { it.isNotBlank() }
                ?: periodMap[startPeriod]?.end?.takeIf { it.isNotBlank() }
                ?: continue
            val courseName = slot.courseName?.takeIf { it.isNotBlank() }
                ?: slot.displayName?.takeIf { it.isNotBlank() }
                ?: continue
            val displayName = slot.displayName?.takeIf { it.isNotBlank() } ?: courseName
            val teachingClassId = slot.teachingClassId?.takeIf { it.isNotBlank() }
                ?: slot.key?.takeIf { it.isNotBlank() }
                ?: "${slot.courseCode.orEmpty()}|${slot.sectionNumber.orEmpty()}|$courseName"
            val teacherText = slot.teachers.joinToString("、").ifBlank { null }

            for (weekNo in weeks) {
                if (weekNo < 1) continue
                val date = Dates.dateOf(startDate, weekNo, weekday) ?: continue
                val dateStr = Dates.format(date)
                val dedupKey = "$teachingClassId|$dateStr|$startPeriod|$endPeriod|${slot.location.orEmpty()}"
                if (!seenKeys.add(dedupKey)) continue

                events.add(
                    ClassEventEntity(
                        teachingClassId = teachingClassId,
                        xnxqdm = termCode,
                        courseCode = slot.courseCode,
                        courseName = courseName,
                        displayName = displayName,
                        date = dateStr,
                        startTime = startTime,
                        endTime = endTime,
                        startPeriod = startPeriod,
                        endPeriod = endPeriod,
                        room = slot.location,
                        teacher = teacherText,
                        weekNo = weekNo,
                        weekday = weekday,
                        isAdjusted = slot.isAdjusted,
                    ),
                )
            }
        }

        return events.sortedWith(
            compareBy<ClassEventEntity> { it.date }
                .thenBy { it.startTime }
                .thenBy { it.startPeriod }
                .thenBy { it.displayName },
        )
    }

    fun toPeriodEntities(termCode: String, periods: List<Period>): List<PeriodEntity> =
        periods.mapNotNull { period ->
            val idx = period.index ?: return@mapNotNull null
            val start = period.start?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val end = period.end?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PeriodEntity(
                xnxqdm = termCode,
                periodIndex = idx,
                name = period.name,
                startTime = start,
                endTime = end,
            )
        }.sortedBy { it.periodIndex }

    fun toCourseEntities(termCode: String, groups: List<CourseGroup>): List<CourseEntity> =
        groups.mapIndexed { index, group ->
            val tcid = group.slots.firstOrNull { !it.teachingClassId.isNullOrBlank() }?.teachingClassId
                ?: "${group.courseCode.orEmpty()}|${group.sectionNumber.orEmpty()}|$index"
            CourseEntity(
                teachingClassId = tcid,
                xnxqdm = termCode,
                courseCode = group.courseCode,
                sectionNumber = group.sectionNumber,
                courseName = group.courseName,
                displayName = group.displayName ?: group.courseName,
                credits = group.credits,
                hours = group.hours,
                teachersText = group.teachers.joinToString("、").ifBlank { null },
                category = group.category,
                nature = group.nature,
            )
        }.distinctBy { it.teachingClassId }

    fun toAdjustmentEntities(termCode: String, adjustments: List<Adjustment>): List<AdjustmentEntity> =
        adjustments.mapIndexed { index, item ->
            AdjustmentEntity(
                wid = item.key?.takeIf { it.isNotBlank() } ?: "${termCode}_adj_$index",
                xnxqdm = termCode,
                courseCode = item.courseCode,
                courseName = item.courseName ?: "未命名课程",
                sectionNumber = item.sectionNumber,
                teachingClassId = item.teachingClassId,
                type = item.type,
                typeLabel = item.typeLabel,
                appliedAt = item.appliedAt,
                fromSummary = formatSide(item.from),
                toSummary = formatSide(item.to),
            )
        }.distinctBy { it.wid }

    fun toProfileEntity(profile: StudentProfile?): StudentProfileEntity? {
        val xh = profile?.studentId?.takeIf { it.isNotBlank() } ?: return null
        return StudentProfileEntity(
            xh = xh,
            name = profile.name?.takeIf { it.isNotBlank() } ?: xh,
            college = profile.college,
            major = profile.major,
            className = profile.className,
        )
    }

    private fun formatSide(side: AdjustmentSide): String {
        val weekday = side.weekday?.takeIf { it in 1..7 }?.let { WEEKDAY_NAMES[it - 1] }
        val periods = if (side.startPeriod != null && side.startPeriod > 0) {
            if (side.endPeriod != null && side.endPeriod > side.startPeriod) {
                "第${side.startPeriod}-${side.endPeriod}节"
            } else {
                "第${side.startPeriod}节"
            }
        } else {
            null
        }
        val weeks = side.weekText?.takeIf { it.isNotBlank() }
        val loc = side.location?.takeIf { it.isNotBlank() }
        return listOfNotNull(weeks, weekday, periods, loc).joinToString(" ").ifBlank { "无" }
    }

    private val WEEKDAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
}
