package com.chenxiao.myphoto.ui.detail

import android.content.Context
import android.graphics.Color as AndroidColor
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import android.net.Uri
import kotlin.math.abs

/**
 * P5 媒体播放组件（M3-T3 live 播放 / M3-T4 视频播放，Media3 1.5.1）。
 * - [rememberExoPlayer]：随组合创建/释放，音频焦点 + 拔耳机暂停；
 * - [ExoPlayerSurface]：PlayerView 包装（fit 居中、透明 shutter、按需控制器）；
 * - [PagerFriendlyPlayerView]：横向拖动交给外层 HorizontalPager（否则视频页无法左右滑翻页）。
 */
@UnstableApi
@Composable
fun rememberExoPlayer(): ExoPlayer {
    val context = LocalContext.current
    return remember {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true
            )
            setHandleAudioBecomingNoisy(true)
        }
    }
}

@UnstableApi
@Composable
fun ExoPlayerSurface(
    player: Player,
    modifier: Modifier = Modifier,
    useController: Boolean
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PagerFriendlyPlayerView(ctx).apply {
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(AndroidColor.TRANSPARENT)
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                setKeepContentOnPlayerReset(true)
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
            view.useController = useController
            if (useController) {
                view.controllerAutoShow = true
                view.controllerShowTimeoutMs = 3000
                view.setControllerHideOnTouch(true)
            }
        }
    )
}

/** 页面不再活跃（翻走）或应用退后台时暂停；回前台且页面活跃时恢复 */
@UnstableApi
@Composable
fun PauseWhenInactive(player: Player, isActive: Boolean) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (isActive) player.playWhenReady = true }
}

/**
 * 横向拖动超过 touchSlop 且明显水平（|dx| > 1.5|dy|）时不再自行消费触摸，
 * 让 Compose 层的 HorizontalPager 接管翻页；竖向/点击仍交给 PlayerView（控制器显隐）。
 */
@UnstableApi
class PagerFriendlyPlayerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : PlayerView(context, attrs) {

    private val touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var horizontalDrag = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                horizontalDrag = false
            }
            MotionEvent.ACTION_MOVE -> if (!horizontalDrag) {
                val dx = abs(ev.x - downX)
                val dy = abs(ev.y - downY)
                if (dx > touchSlopPx && dx > dy * 1.5f) {
                    horizontalDrag = true
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (horizontalDrag) {
                horizontalDrag = false
                return false
            }
        }
        return if (horizontalDrag) false else super.dispatchTouchEvent(ev)
    }
}

@UnstableApi
fun prepareFilePlayer(player: ExoPlayer, file: java.io.File, autoPlay: Boolean) {
    player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
    player.prepare()
    player.playWhenReady = autoPlay
}
