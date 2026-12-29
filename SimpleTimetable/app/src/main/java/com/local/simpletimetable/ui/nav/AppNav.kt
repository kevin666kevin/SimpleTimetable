package com.local.simpletimetable.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.local.simpletimetable.AppContainer
import com.local.simpletimetable.ui.course.CourseEditScreen
import com.local.simpletimetable.ui.eduimport.EduWebImportScreen
import com.local.simpletimetable.ui.importocr.ImportScreen
import com.local.simpletimetable.ui.settings.SectionTimeScreen
import com.local.simpletimetable.ui.settings.SettingsScreen
import com.local.simpletimetable.ui.settings.TimetableManageScreen
import com.local.simpletimetable.ui.today.TodayScreen
import com.local.simpletimetable.ui.week.WeekScreen
import kotlinx.coroutines.launch

private object Routes {
    const val WEEK = "week"
    const val TODAY = "today"
    const val SETTINGS = "settings"
    const val IMPORT = "import"
    const val EDU_WEB_IMPORT = "edu_web_import"
    const val COURSE_EDIT = "course_edit?courseId={courseId}&day={day}&sec={sec}"
    const val TIMETABLE_MANAGE = "timetable_manage"
    const val SECTION_TIME = "section_time"

    fun courseEdit(courseId: Long? = null, day: Int? = null, sec: Int? = null): String {
        val c = courseId ?: -1L
        val d = day ?: -1
        val s = sec ?: -1
        return "course_edit?courseId=$c&day=$d&sec=$s"
    }
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

private val bottomTabs = listOf(
    BottomNavTab(Routes.WEEK, "课表", Icons.Outlined.CalendarViewWeek, Icons.Filled.CalendarViewWeek),
    BottomNavTab(Routes.TODAY, "今日", Icons.Outlined.Today, Icons.Filled.Today),
    BottomNavTab(Routes.SETTINGS, "设置", Icons.Outlined.Settings, Icons.Filled.Settings),
)

@Composable
fun AppNav(container: AppContainer) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in listOf(Routes.WEEK, Routes.TODAY, Routes.SETTINGS)

    val weekSnackbar = remember { SnackbarHostState() }
    val settingsSnackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    val dest = backStackEntry?.destination
                    bottomTabs.forEach { tab ->
                        val selected = dest?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.icon,
                                    contentDescription = tab.label,
                                )
                            },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.WEEK,
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            composable(Routes.WEEK) {
                WeekScreen(
                    repository = container.repository,
                    settingsStore = container.settingsStore,
                    onOpenImport = { navController.navigate(Routes.IMPORT) },
                    onOpenEduImport = { navController.navigate(Routes.EDU_WEB_IMPORT) },
                    onAddCourse = { day, sec ->
                        navController.navigate(Routes.courseEdit(day = day, sec = sec))
                    },
                    onEditCourse = { courseId ->
                        navController.navigate(Routes.courseEdit(courseId = courseId))
                    },
                    onManageTimetables = { navController.navigate(Routes.TIMETABLE_MANAGE) },
                    snackbarHostState = weekSnackbar,
                )
            }

            composable(Routes.TODAY) {
                TodayScreen(
                    repository = container.repository,
                    onEditCourse = { courseId ->
                        navController.navigate(Routes.courseEdit(courseId = courseId))
                    },
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    repository = container.repository,
                    settingsStore = container.settingsStore,
                    backupManager = container.backupManager,
                    onOpenTimetableManage = { navController.navigate(Routes.TIMETABLE_MANAGE) },
                    onOpenSectionTime = { navController.navigate(Routes.SECTION_TIME) },
                    onOpenImport = { navController.navigate(Routes.IMPORT) },
                    onOpenEduImport = { navController.navigate(Routes.EDU_WEB_IMPORT) },
                    snackbarHostState = settingsSnackbar,
                )
            }

            composable(Routes.IMPORT) {
                ImportScreen(
                    ocrEngine = container.ocrEngine,
                    repository = container.repository,
                    onBack = { navController.popBackStack() },
                    onImported = { count ->
                        navController.popBackStack(Routes.WEEK, inclusive = false)
                        scope.launch {
                            weekSnackbar.showSnackbar("已成功导入 $count 门课程")
                        }
                    },
                )
            }

            composable(Routes.EDU_WEB_IMPORT) {
                EduWebImportScreen(
                    repository = container.repository,
                    settingsStore = container.settingsStore,
                    onBack = { navController.popBackStack() },
                    onImported = { targetName, count ->
                        navController.popBackStack(Routes.WEEK, inclusive = false)
                        scope.launch {
                            weekSnackbar.showSnackbar("已从教务系统导入 $count 门课程到「$targetName」")
                        }
                    },
                )
            }

            composable(
                route = Routes.COURSE_EDIT,
                arguments = listOf(
                    navArgument("courseId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("day") { type = NavType.IntType; defaultValue = -1 },
                    navArgument("sec") { type = NavType.IntType; defaultValue = -1 },
                ),
            ) { entry ->
                val courseId = entry.arguments?.getLong("courseId")?.takeIf { it > 0L }
                val day = entry.arguments?.getInt("day")?.takeIf { it in 1..7 }
                val sec = entry.arguments?.getInt("sec")?.takeIf { it >= 1 }
                CourseEditScreen(
                    repository = container.repository,
                    courseId = courseId,
                    initialDay = day,
                    initialStartSection = sec,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(Routes.TIMETABLE_MANAGE) {
                TimetableManageScreen(
                    repository = container.repository,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(Routes.SECTION_TIME) {
                SectionTimeScreen(
                    repository = container.repository,
                    settingsStore = container.settingsStore,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
