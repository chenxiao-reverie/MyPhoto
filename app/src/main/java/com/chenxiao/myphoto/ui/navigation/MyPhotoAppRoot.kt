package com.chenxiao.myphoto.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.chenxiao.myphoto.AppViewModel
import com.chenxiao.myphoto.ui.components.BottomNavBar
import com.chenxiao.myphoto.ui.detail.DetailScreen
import com.chenxiao.myphoto.ui.filter.FilterResultScreen
import com.chenxiao.myphoto.ui.gallery.GalleryScreen
import com.chenxiao.myphoto.ui.stats.StatsScreen
import com.chenxiao.myphoto.ui.template.TemplateEditorScreen
import com.chenxiao.myphoto.ui.template.TemplateScreen
import com.chenxiao.myphoto.ui.trash.TrashScreen
import com.chenxiao.myphoto.ui.theme.myPhoto

/** 页面过渡 / 底栏显隐时长 */
private const val TRANSITION_MS = 220

/**
 * 根导航（UI 规格 §3）：底部 3 Tab 顶层 destination；
 * 详情页等二级页面从相册 Tab 入栈、无底栏（沉浸式）。
 *
 * 过渡模型（M3 真机回归）：新页淡入盖在旧页上、返回时顶层淡出露出下层，不做交叉淡入
 * （默认 700ms 交叉淡入会把照片「透」在网格下面）；各页面在 destination 内部各自应用状态栏 / 底栏内边距，
 * 不随 currentRoute 瞬变——否则返回的第一帧详情页会被挤压、底栏瞬现。
 */
@Composable
fun MyPhotoAppRoot() {
    val navController: NavHostController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Activity 级 VM（底栏回收站圆点）
    val appViewModel: AppViewModel = hiltViewModel(LocalContext.current as ComponentActivity)
    val trashCount by appViewModel.trashCount.collectAsState()

    val showBottomBar = currentRoute in Routes.topLevel
    val density = LocalDensity.current
    var barHeightPx by remember { mutableIntStateOf(0) }

    Scaffold(
        containerColor = myPhoto().bg,
        bottomBar = {
            // 底栏隐藏时用同高 Spacer 占位 → innerPadding.bottom 恒定，页面切换时内容区不跳动；
            // 显隐用 220ms 淡入淡出，与页面过渡同步（淡出完成后移除，不拦截详情页触摸）
            Box(Modifier.fillMaxWidth()) {
                if (!showBottomBar && barHeightPx > 0) {
                    Spacer(Modifier.height(with(density) { barHeightPx.toDp() }))
                }
                AnimatedVisibility(
                    visible = showBottomBar,
                    enter = fadeIn(tween(TRANSITION_MS)),
                    exit = fadeOut(tween(TRANSITION_MS))
                ) {
                    BottomNavBar(
                        currentRoute = currentRoute ?: Routes.GALLERY,
                        trashCount = trashCount,
                        modifier = Modifier.onSizeChanged { barHeightPx = it.height },
                        onSelect = { route ->
                            navController.navigate(route) {
                                popUpTo(Routes.GALLERY) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.GALLERY,
            modifier = Modifier.fillMaxSize(),
            enterTransition = { fadeIn(tween(TRANSITION_MS)) },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { fadeOut(tween(TRANSITION_MS)) }
        ) {
            composable(Routes.GALLERY) {
                PageInsets(innerPadding, withBottom = true) {
                    GalleryScreen(
                        onOpenDetail = { itemId -> navController.navigate(Routes.detail(itemId)) },
                        onOpenFilterResult = { spec, title ->
                            navController.navigate(Routes.filterResult(spec, title))
                        },
                        onOpenTemplates = { navController.navigate(Routes.TEMPLATES) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onOpenTasks = { navController.navigate(Routes.TASKS) }
                    )
                }
            }
            composable(Routes.STATS) {
                PageInsets(innerPadding, withBottom = true) {
                    StatsScreen(
                        onDrillDown = { spec, title ->
                            navController.navigate(Routes.filterResult(spec, title))
                        }
                    )
                }
            }
            composable(Routes.TRASH) {
                PageInsets(innerPadding, withBottom = true) { TrashScreen() }
            }
            composable(Routes.TASKS) {
                PageInsets(innerPadding, withBottom = false) {
                    com.chenxiao.myphoto.ui.tasks.TasksScreen(
                        onBack = { navController.popBackStack() }
                    )
                }
            }
            composable(Routes.SETTINGS) {
                PageInsets(innerPadding, withBottom = false) {
                    com.chenxiao.myphoto.ui.settings.SettingsScreen(
                        onBack = { navController.popBackStack() }
                    )
                }
            }
            composable(Routes.TEMPLATES) {
                PageInsets(innerPadding, withBottom = false) {
                    TemplateScreen(
                        onBack = { navController.popBackStack() },
                        onEditTemplate = { id -> navController.navigate(Routes.templateEditor(id)) },
                        onCreateTemplate = { navController.navigate(Routes.templateEditor(Routes.NEW_TEMPLATE_ID)) },
                        onEditCompressTemplate = { id -> navController.navigate(Routes.compressTemplateEditor(id)) },
                        onCreateCompressTemplate = {
                            navController.navigate(
                                Routes.compressTemplateEditor(com.chenxiao.myphoto.ui.template.CompressTemplateEditorViewModel.NEW_ID)
                            )
                        }
                    )
                }
            }
            composable(
                route = Routes.TEMPLATE_EDITOR,
                arguments = listOf(
                    navArgument(Routes.TEMPLATE_EDITOR_ARG_ID) { type = NavType.LongType }
                )
            ) {
                PageInsets(innerPadding, withBottom = false) {
                    TemplateEditorScreen(onBack = { navController.popBackStack() })
                }
            }
            composable(
                route = Routes.COMPRESS_TEMPLATE_EDITOR,
                arguments = listOf(
                    navArgument(Routes.COMPRESS_TEMPLATE_EDITOR_ARG_ID) { type = NavType.LongType }
                )
            ) {
                PageInsets(innerPadding, withBottom = false) {
                    com.chenxiao.myphoto.ui.template.CompressTemplateEditorScreen(
                        onBack = { navController.popBackStack() }
                    )
                }
            }
            composable(
                route = Routes.FILTER_RESULT,
                arguments = listOf(
                    navArgument(Routes.FILTER_ARG_SPEC) { type = NavType.StringType },
                    navArgument(Routes.FILTER_ARG_TITLE) { type = NavType.StringType }
                )
            ) {
                PageInsets(innerPadding, withBottom = false) {
                    FilterResultScreen(
                        onBack = { navController.popBackStack() },
                        onOpenDetail = { itemId -> navController.navigate(Routes.detail(itemId)) }
                    )
                }
            }
            composable(
                route = Routes.DETAIL,
                arguments = listOf(
                    navArgument(Routes.DETAIL_ARG_ITEM_ID) { type = NavType.LongType }
                )
            ) { entry ->
                // 沉浸式全屏：不应用任何 inset（详情页自绘 statusBarsPadding 顶栏）
                val itemId = entry.arguments?.getLong(Routes.DETAIL_ARG_ITEM_ID) ?: 0L
                DetailScreen(
                    itemId = itemId,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}

/**
 * 非沉浸页面应用 Scaffold 内边距：状态栏；顶层页（有底栏）再加底栏高度。
 * 放在各 destination 内部 → 过渡期间出入两页各用各的 inset，不会因 currentRoute 切换而整体跳动。
 */
@Composable
private fun PageInsets(
    padding: PaddingValues,
    withBottom: Boolean,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = padding.calculateTopPadding())
            .then(if (withBottom) Modifier.padding(bottom = padding.calculateBottomPadding()) else Modifier)
    ) {
        content()
    }
}
