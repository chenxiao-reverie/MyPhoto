package com.chenxiao.myphoto.ui.navigation

import android.net.Uri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.createGraph
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.chenxiao.myphoto.data.filter.FilterSpec
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** P3 导航参数：FilterSpec JSON 经 navigate(route) 后应完整还原（M2 真机回归） */
@RunWith(RobolectricTestRunner::class)
class FilterResultRouteArgsTest {

    @Test
    fun `模板 spec 经路由往返不变`() {
        val spec = FilterSpec(templateId = 3, sizeCat = "ALL", sizeOp = "GE", sizeMinMb = 35)
        val title = "一刻相册超限"
        val route = Routes.filterResult(spec, title)
        println("route=$route")

        val navController = NavHostController(org.robolectric.RuntimeEnvironment.getApplication())
        navController.navigatorProvider.addNavigator(androidx.navigation.compose.ComposeNavigator())
        navController.setViewModelStore(ViewModelStore())
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        owner.registry.currentState = Lifecycle.State.RESUMED
        navController.setLifecycleOwner(owner)
        navController.graph = navController.createGraph(startDestination = Routes.GALLERY) {
            composable(Routes.GALLERY) {}
            composable(
                route = Routes.FILTER_RESULT,
                arguments = listOf(
                    navArgument(Routes.FILTER_ARG_SPEC) { type = NavType.StringType },
                    navArgument(Routes.FILTER_ARG_TITLE) { type = NavType.StringType }
                )
            ) {}
        }

        navController.navigate(route)
        val args = navController.currentBackStackEntry?.arguments
        assertNotNull(args)
        val raw = args!!.getString(Routes.FILTER_ARG_SPEC)!!
        println("rawSpec=$raw")
        val json = if (raw.startsWith("%")) Uri.decode(raw) else raw
        assertEquals(spec, Json { ignoreUnknownKeys = true }.decodeFromString(FilterSpec.serializer(), json))
        assertEquals(title, args.getString(Routes.FILTER_ARG_TITLE))
    }

    @Test
    fun `P6下钻 spec 经路由往返保留新增字段`() {
        val spec = FilterSpec(
            focalBands = listOf("UNKNOWN"),
            categories = listOf("PHOTO"),
            parentDirs = listOf("/sdcard/DCIM/Camera"),
            cameraRefs = listOf(
                com.chenxiao.myphoto.data.filter.CameraRef("Sony", "ILCE-7C"),
                com.chenxiao.myphoto.data.filter.CameraRef()
            )
        )
        val route = Routes.filterResult(spec, "未知 · 12 项")
        val raw = route.substringAfter("filterResult/").substringBefore("/")
        val json = if (raw.startsWith("%")) Uri.decode(raw) else raw
        assertEquals(
            spec,
            Json { ignoreUnknownKeys = true }.decodeFromString(FilterSpec.serializer(), json)
        )
    }
}
