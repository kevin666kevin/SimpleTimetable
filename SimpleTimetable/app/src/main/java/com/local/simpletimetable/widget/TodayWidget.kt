package com.local.simpletimetable.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.local.simpletimetable.MainActivity
import com.local.simpletimetable.SimpleTimetableApp
import com.local.simpletimetable.domain.ClassProgressStatus
import com.local.simpletimetable.domain.SemesterStatus
import com.local.simpletimetable.domain.TodayClassItem
import com.local.simpletimetable.domain.WeekCalculator
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class TodayWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as? SimpleTimetableApp
        val today = LocalDate.now()
        val now = LocalDateTime.now()

        var timetableName = "简课表"
        var subtitle = "${today.monthValue}月${today.dayOfMonth}日 ${WeekCalculator.dayOfWeekFullName(today.dayOfWeek.value)}"
        var todayItems: List<TodayClassItem> = emptyList()

        if (app != null) {
            val repo = app.container.repository
            val tt = repo.getActiveTimetable()
            timetableName = tt.name
            val weekInfo = WeekCalculator.currentWeekInfo(tt.startDate, tt.totalWeeks, today)
            val weekLabel = when (weekInfo.status) {
                SemesterStatus.BEFORE_START -> "未开学"
                SemesterStatus.IN_PROGRESS -> "第${weekInfo.rawWeek}周"
                SemesterStatus.ENDED -> "已结课"
            }
            subtitle = "$weekLabel · ${today.monthValue}/${today.dayOfMonth} ${WeekCalculator.dayOfWeekShortName(today.dayOfWeek.value)}"
            val courses = repo.getCoursesWithSlots(tt.id)
            val times = repo.getSectionTimes(tt.id)
            todayItems = WeekCalculator.scheduleForDate(tt, courses, times, today, now)
        }

        provideContent {
            GlanceTheme {
                TodayWidgetContent(
                    timetableName = timetableName,
                    subtitle = subtitle,
                    items = todayItems,
                )
            }
        }
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        TodayWidget().updateAll(context)
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()
}

@Composable
private fun TodayWidgetContent(
    timetableName: String,
    subtitle: String,
    items: List<TodayClassItem>,
) {
    val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(20.dp)
            .padding(14.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = timetableName,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    ),
                    maxLines = 1,
                )
            }
            Box(
                modifier = GlanceModifier
                    .background(GlanceTheme.colors.secondaryContainer)
                    .cornerRadius(12.dp)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clickable(actionRunCallback<RefreshWidgetAction>()),
            ) {
                Text(
                    text = "刷新",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSecondaryContainer,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(10.dp))

        if (items.isEmpty()) {
            Box(
                modifier = GlanceModifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "今日暂无课程，好好休息",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 13.sp,
                    ),
                )
            }
        } else {
            LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                items(items) { item ->
                    val statusTag = when (item.status) {
                        ClassProgressStatus.ONGOING -> "上课中"
                        ClassProgressStatus.UPCOMING -> if (item.minutesDiff < 60) "${item.minutesDiff}分钟后" else ""
                        ClassProgressStatus.FINISHED -> "已结束"
                    }
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable(actionStartActivity<MainActivity>()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = GlanceModifier
                                .width(4.dp)
                                .height(34.dp)
                                .background(ColorProvider(Color(item.course.color)))
                                .cornerRadius(2.dp),
                        ) {}
                        Spacer(modifier = GlanceModifier.width(8.dp))
                        Column(modifier = GlanceModifier.defaultWeight()) {
                            Text(
                                text = item.course.name,
                                style = TextStyle(
                                    color = if (item.status == ClassProgressStatus.FINISHED) {
                                        GlanceTheme.colors.onSurfaceVariant
                                    } else {
                                        GlanceTheme.colors.onSurface
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                maxLines = 1,
                            )
                            val detail = buildList {
                                add("${item.startTime.format(timeFmt)}-${item.endTime.format(timeFmt)}")
                                if (item.slot.location.isNotBlank()) add(item.slot.location)
                            }.joinToString(" · ")
                            Text(
                                text = detail,
                                style = TextStyle(
                                    color = GlanceTheme.colors.onSurfaceVariant,
                                    fontSize = 11.sp,
                                ),
                                maxLines = 1,
                            )
                        }
                        if (statusTag.isNotEmpty()) {
                            Spacer(modifier = GlanceModifier.width(6.dp))
                            Text(
                                text = statusTag,
                                style = TextStyle(
                                    color = if (item.status == ClassProgressStatus.ONGOING) {
                                        GlanceTheme.colors.primary
                                    } else {
                                        GlanceTheme.colors.onSurfaceVariant
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}
