package com.chenxiao.myphoto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.chenxiao.myphoto.ui.navigation.MyPhotoAppRoot
import com.chenxiao.myphoto.ui.theme.MyPhotoTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * 单 Activity + Compose Navigation（方案书 §13，UI 规格 §3）。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyPhotoTheme {
                MyPhotoAppRoot()
            }
        }
    }
}
