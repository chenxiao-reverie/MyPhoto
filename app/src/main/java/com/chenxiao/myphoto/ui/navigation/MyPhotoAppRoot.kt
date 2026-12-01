package com.chenxiao.myphoto.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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

/**
 * 根导航（UI 规格 §3）：底部 3 Tab 顶层 destination；
 * 详情页等二级页面从相册 Tab 入栈、无底栏（沉浸式）。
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

    Scaffold(
        containerColor = myPhoto().bg,
        bottomBar = {
            if (showBottomBar) {
                BottomNavBar(
                    currentRoute = currentRoute ?: Routes.GALLERY,
                    trashCount = trashCount
                ) { route ->
                    navController.navigate(route) {
                        popUpTo(Routes.GALLERY) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.GALLERY,
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    // 二级页面同样避开状态栏；仅详情页沉浸式全屏（自绘 statusBarsPadding 顶栏）
                    top = if (currentRoute == Routes.DETAIL) 0.dp else innerPadding.calculateTopPadding(),
                    bottom = if (showBottomBar) innerPadding.calculateBottomPadding() else 0.dp
                )
        ) {
            composable(Routes.GALLERY) {
                GalleryScreen(
                    onOpenDetail = { itemId -> navController.navigate(Routes.detail(itemId)) },
                    onOpenFilterResult = { spec, title ->
                        navController.navigate(Routes.filterResult(spec, title))
                    },
                    onOpenTemplates = { navController.navigate(Routes.TEMPLATES) }
                )
            }
            composable(Routes.STATS) { StatsScreen() }
            composable(Routes.TRASH) { TrashScreen() }
            composable(Routes.TEMPLATES) {
                TemplateScreen(
                    onBack = { navController.popBackStack() },
                    onEditTemplate = { id -> navController.navigate(Routes.templateEditor(id)) },
                    onCreateTemplate = { navController.navigate(Routes.templateEditor(Routes.NEW_TEMPLATE_ID)) }
                )
            }
            composable(
                route = Routes.TEMPLATE_EDITOR,
                arguments = listOf(
                    navArgument(Routes.TEMPLATE_EDITOR_ARG_ID) { type = NavType.LongType }
                )
            ) {
                TemplateEditorScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = Routes.FILTER_RESULT,
                arguments = listOf(
                    navArgument(Routes.FILTER_ARG_SPEC) { type = NavType.StringType },
                    navArgument(Routes.FILTER_ARG_TITLE) { type = NavType.StringType }
                )
            ) {
                FilterResultScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDetail = { itemId -> navController.navigate(Routes.detail(itemId)) }
                )
            }
            composable(
                route = Routes.DETAIL,
                arguments = listOf(
                    navArgument(Routes.DETAIL_ARG_ITEM_ID) { type = NavType.LongType }
                )
            ) { entry ->
                val itemId = entry.arguments?.getLong(Routes.DETAIL_ARG_ITEM_ID) ?: 0L
                DetailScreen(
                    itemId = itemId,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
