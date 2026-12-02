package com.chenxiao.myphoto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.chenxiao.myphoto.data.trash.TrashScheduler
import com.chenxiao.myphoto.ui.navigation.MyPhotoAppRoot
import com.chenxiao.myphoto.ui.theme.MyPhotoTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 单 Activity + Compose Navigation（方案书 §13，UI 规格 §3）。
 * 启动时确保回收站保留期检查已排期（每日）并触发一次即时检查（M4-T2）。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var trashScheduler: TrashScheduler

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        trashScheduler.ensureScheduled()
        trashScheduler.checkNow()
        setContent {
            MyPhotoTheme {
                MyPhotoAppRoot()
            }
        }
    }
}
