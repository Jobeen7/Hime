// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.image

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import android.view.View

/**
 * 视频背景层：一个静音循环解码器，只在键盘可见时播。
 *
 * 性能红线：不取音频焦点、音量恒 0；输入法不可见（窗口隐藏/
 * 视图隐藏/detach）即暂停并在 detach 时释放解码器；省电模式或
 * 系统关动画时暂停（窗口每秒复查门控后调 [setActive]）；
 * 文件大小/时长/像素上限在导入时已校验（BackgroundStudioLogic），
 * 本层不再解大图。播放位置按路径记忆（上限 32 条），收起再弹
 * 出接着播。解码错误回调窗口回落图片/纯色背景，永不空白卡死。
 */
class VideoBackgroundView(context: Context) :
    TextureView(context), TextureView.SurfaceTextureListener {

    /** 当前视频文件路径（窗口喂入；变化时重建解码器）。 */
    var videoPath: String? = null
        set(value) {
            if (field == value) return
            field = value
            releasePlayer()
            if (value != null && isAvailable) {
                surfaceTexture?.let { startPlayer(it) }
            }
        }

    /** 解码/播放错误回调（窗口回落静态背景用）。 */
    var onError: (() -> Unit)? = null

    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var active = true

    init {
        isOpaque = true
        surfaceTextureListener = this
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** 窗口门控：false 时暂停（省电/关动画/面板盖住等）。 */
    fun setActive(value: Boolean) {
        active = value
        syncPlayback()
    }

    /** 门控复查（省电/系统动画）：窗口时钟每秒调，状态变了才动播放器。 */
    fun refreshGate() {
        val powerSave = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.isPowerSaveMode == true
        val animationsOn = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) != 0f
        setActive(BackgroundStudioLogic.gateAllows(
            enabled = true,
            visible = isShown && windowVisibility == View.VISIBLE,
            powerSave = powerSave,
            animationsOn = animationsOn,
            hasImage = videoPath != null,
        ))
    }

    private fun syncPlayback() {
        val p = player ?: return
        if (!prepared) return
        runCatching {
            if (active && isShown && windowVisibility == View.VISIBLE) {
                p.start()
            } else if (p.isPlaying) {
                p.pause()
            }
        }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (videoPath != null) startPlayer(texture)
    }

    private fun startPlayer(texture: SurfaceTexture) {
        val path = videoPath ?: return
        releasePlayer()
        surface = Surface(texture)
        val p = MediaPlayer()
        player = p
        try {
            p.setVolume(0f, 0f)
            p.isLooping = true
            p.setSurface(surface)
            p.setOnPreparedListener { mp ->
                if (player === mp) {
                    prepared = true
                    fitVideo()
                    val position = synchronized(positions) { positions[path] ?: 0 }
                    if (position > 0 && position < mp.duration) {
                        mp.setOnSeekCompleteListener { ready ->
                            if (player === ready) syncPlayback()
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            mp.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
                        } else {
                            mp.seekTo(position)
                        }
                    } else {
                        syncPlayback()
                    }
                }
            }
            p.setOnErrorListener { _, _, _ ->
                releasePlayer()
                onError?.invoke()
                true
            }
            require(java.io.File(path).isFile)
            p.setDataSource(path)
            p.prepareAsync()
        } catch (_: Exception) {
            releasePlayer()
            onError?.invoke()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        syncPlayback()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        syncPlayback()
    }

    /** 铺满裁剪（cover）：按视频与视图宽高比缩放纹理，居中裁掉溢出。 */
    private fun fitVideo() {
        val p = player ?: return
        if (!prepared || width <= 0 || height <= 0 ||
            p.videoWidth <= 0 || p.videoHeight <= 0
        ) return
        val ratio = p.videoWidth.toFloat() / p.videoHeight
        val viewRatio = width.toFloat() / height
        val sx = if (ratio > viewRatio) ratio / viewRatio else 1f
        val sy = if (ratio < viewRatio) viewRatio / ratio else 1f
        setTransform(
            android.graphics.Matrix().apply {
                setScale(sx, sy, width / 2f, height / 2f)
            },
        )
    }

    override fun onSurfaceTextureSizeChanged(
        texture: SurfaceTexture,
        width: Int,
        height: Int,
    ) {
        fitVideo()
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        releasePlayer()
        return true
    }

    override fun onDetachedFromWindow() {
        releasePlayer()
        super.onDetachedFromWindow()
    }

    /** 释放解码器与 Surface（记住播放位置供下次续播）。 */
    fun releasePlayer() {
        val path = videoPath
        if (prepared && path != null) {
            player?.let { p ->
                runCatching { p.currentPosition }.getOrNull()?.let { position ->
                    synchronized(positions) { positions[path] = position }
                }
            }
        }
        prepared = false
        player?.let { p ->
            player = null
            p.setOnPreparedListener(null)
            p.setOnErrorListener(null)
            runCatching { p.release() }
        }
        surface?.release()
        surface = null
    }

    companion object {
        /** 播放位置记忆（按路径，上限 32 条 LRU）。 */
        private val positions = object : LinkedHashMap<String, Int>(32, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Int>?,
            ): Boolean = size > 32
        }
    }
}
