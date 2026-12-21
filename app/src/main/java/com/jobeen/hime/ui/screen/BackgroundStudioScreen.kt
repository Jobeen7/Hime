// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.skin.image.BackgroundStudioLogic
import com.jobeen.hime.skin.image.BackgroundStudioStore
import com.jobeen.hime.skin.image.SkinImageStoreLogic
import com.jobeen.hime.skin.image.UserBackgroundStore
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismRadio
import com.jobeen.hime.ui.theme.prism.prismColors
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 背景摆放与动态页（皮肤页自选背景组唯一入口进）：摆放调整
 * （拖动/双指缩放/吸附/预设/一键同摆放）、动态背景（效果/速度）、
 * 轮播图片（主图外最多 8 张）、视频背景（有界导入）、镜像延伸
 * 开关。全部落盘走 BackgroundStudioStore，键盘窗口经偏好监听
 * 刷新生效；本页不新开第二入口。
 */
@Composable
fun BackgroundStudioScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(BackgroundStudioStore.read(context)) }
    var mainAsset by remember {
        mutableStateOf(UserBackgroundStore.getOverrideAssetId(context))
    }
    // 当前编辑摆放的目标图（主图或某张轮播图）。
    var targetAsset by remember { mutableStateOf(mainAsset) }
    var placement by remember(targetAsset, settings.placements) {
        mutableStateOf(
            targetAsset?.let { settings.placements[it] }
                ?: BackgroundStudioLogic.Placement.DEFAULT,
        )
    }
    val savedText = stringResource(R.string.bg_studio_saved)
    val failedText = stringResource(R.string.bg_studio_failed)
    val slideFullText = stringResource(R.string.bg_studio_slide_full)
    val slideDuplicateText = stringResource(R.string.bg_studio_slide_duplicate)
    val videoTooLongText = stringResource(R.string.bg_studio_video_too_long)
    val videoTooLargeText = stringResource(R.string.bg_studio_video_too_large)
    val videoOverLimitText = stringResource(R.string.bg_studio_video_over_limit)
    val videoUnsupportedText = stringResource(R.string.bg_studio_video_unsupported)

    fun refresh() {
        settings = BackgroundStudioStore.read(context)
        mainAsset = UserBackgroundStore.getOverrideAssetId(context)
        if (targetAsset != null && targetAsset != mainAsset &&
            targetAsset !in settings.slides
        ) {
            targetAsset = mainAsset
        }
    }

    // 手势停顿 400ms 后落盘（拖动中只改本地态，不刷偏好监听）。
    LaunchedEffect(placement, targetAsset) {
        val asset = targetAsset ?: return@LaunchedEffect
        delay(400)
        withContext(Dispatchers.IO) {
            BackgroundStudioStore.setPlacement(context, asset, placement)
        }
    }

    val slidePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            var added = 0
            var failure: BackgroundStudioStore.SlideFailure? = null
            for (uri in uris) {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val cap =
                                SkinImageStoreLogic.MAX_IMPORT_IMAGE_BYTES.toInt() + 1
                            val buf = ByteArray(cap)
                            var total = 0
                            while (total < cap) {
                                val n = input.read(buf, total, cap - total)
                                if (n <= 0) break
                                total += n
                            }
                            buf.copyOf(total)
                        }
                    }.getOrNull()
                } ?: continue
                when (val result = withContext(Dispatchers.IO) {
                    BackgroundStudioStore.addSlide(context, bytes)
                }) {
                    is BackgroundStudioStore.SlideResult.Ok -> added++
                    is BackgroundStudioStore.SlideResult.Failed -> {
                        failure = result.reason
                        if (result.reason ==
                            BackgroundStudioStore.SlideFailure.FULL
                        ) break
                    }
                }
            }
            refresh()
            val text = when {
                added > 0 -> savedText
                failure == BackgroundStudioStore.SlideFailure.FULL -> slideFullText
                failure == BackgroundStudioStore.SlideFailure.DUPLICATE ->
                    slideDuplicateText
                else -> failedText
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // 有界流式落临时文件：超上限即停，不整读进内存。
                    val tmp = File(context.cacheDir, "bg_video_pick.tmp")
                    var total = 0L
                    val cap = BackgroundStudioLogic.MAX_VIDEO_BYTES + 1
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (total < cap) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                total += n
                                output.write(buf, 0, n)
                            }
                        }
                    } ?: return@runCatching null
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(tmp.absolutePath)
                        val duration = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_DURATION,
                        )?.toLongOrNull() ?: 0L
                        val width = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
                        )?.toIntOrNull() ?: 0
                        val height = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
                        )?.toIntOrNull() ?: 0
                        BackgroundStudioStore.saveVideo(
                            context, tmp, duration, width, height,
                        )
                    } finally {
                        retriever.release()
                        tmp.delete()
                    }
                }.getOrNull()
            }
            refresh()
            val text = when (result) {
                is BackgroundStudioStore.VideoResult.Ok -> savedText
                is BackgroundStudioStore.VideoResult.Failed -> when (result.reason) {
                    BackgroundStudioLogic.VideoFailure.TOO_LONG -> videoTooLongText
                    BackgroundStudioLogic.VideoFailure.TOO_LARGE_PIXELS ->
                        videoTooLargeText
                    BackgroundStudioLogic.VideoFailure.OVER_LIMIT ->
                        videoOverLimitText
                    BackgroundStudioLogic.VideoFailure.UNSUPPORTED_FORMAT ->
                        videoUnsupportedText
                    BackgroundStudioLogic.VideoFailure.IO_ERROR -> failedText
                }
                null -> failedText
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.bg_studio_title),
        onBack = onBack,
    ) {
        // ---- 摆放调整 ----
        SettingsGroup(title = stringResource(R.string.bg_studio_placement_group)) {
            if (mainAsset == null && settings.slides.isEmpty()) {
                NavRow(
                    title = stringResource(R.string.bg_studio_no_image),
                    subtitle = stringResource(R.string.bg_studio_no_image_sub),
                    onClick = {},
                    enabled = false,
                )
            } else {
                val targets = listOfNotNull(mainAsset) + settings.slides
                for ((index, asset) in targets.withIndex()) {
                    PrismRow(
                        title = if (index == 0 && asset == mainAsset) {
                            stringResource(R.string.bg_studio_main_image)
                        } else {
                            stringResource(
                                R.string.bg_studio_slide_n,
                                settings.slides.indexOf(asset) + 1,
                            )
                        },
                        subtitle = if (asset == targetAsset) {
                            stringResource(R.string.bg_studio_editing)
                        } else {
                            null
                        },
                        onClick = { targetAsset = asset },
                        horizontalPadding = 0.dp,
                        showChevron = false,
                        trailing = {
                            PrismRadio(
                                selected = asset == targetAsset,
                                onClick = { targetAsset = asset },
                            )
                        },
                    )
                }
                targetAsset?.let { asset ->
                    PlacementEditor(
                        assetId = asset,
                        placement = placement,
                        onPlacementChange = { placement = it },
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PresetButton(
                            stringResource(R.string.bg_studio_fit_cover),
                            Modifier.weight(1f),
                            selected = placement.fit == "cover",
                        ) {
                            placement = BackgroundStudioLogic.Placement("cover")
                        }
                        PresetButton(
                            stringResource(R.string.bg_studio_fit_height),
                            Modifier.weight(1f),
                            selected = placement.fit == "fit_height",
                        ) {
                            placement = BackgroundStudioLogic.Placement("fit_height")
                        }
                        PresetButton(
                            stringResource(R.string.bg_studio_fit_width),
                            Modifier.weight(1f),
                            selected = placement.fit == "fit_width",
                        ) {
                            placement = BackgroundStudioLogic.Placement("fit_width")
                        }
                    }
                    NavRow(
                        title = stringResource(R.string.bg_studio_apply_all),
                        subtitle = stringResource(R.string.bg_studio_apply_all_sub),
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    BackgroundStudioStore.applyPlacementToAll(
                                        context, targets, placement,
                                    )
                                }
                                refresh()
                                Toast.makeText(
                                    context, savedText, Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    )
                }
            }
        }

        // ---- 动态背景 ----
        SettingsGroup(title = stringResource(R.string.bg_studio_motion_group)) {
            SwitchRow(
                title = stringResource(R.string.bg_studio_motion_enabled),
                subtitle = stringResource(R.string.bg_studio_motion_sub),
                checked = settings.motionEnabled,
                onCheckedChange = { enabled ->
                    BackgroundStudioStore.setMotionEnabled(context, enabled)
                    refresh()
                },
            )
            ScreenComponent.GroupDivider()
            Row(
                modifier = Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (effect in BackgroundStudioLogic.MotionEffect.entries) {
                    PrismSmallButton(
                        text = stringResource(
                            when (effect) {
                                BackgroundStudioLogic.MotionEffect.ZOOM_IN ->
                                    R.string.bg_studio_effect_zoom_in
                                BackgroundStudioLogic.MotionEffect.ZOOM_OUT ->
                                    R.string.bg_studio_effect_zoom_out
                                BackgroundStudioLogic.MotionEffect.PAN ->
                                    R.string.bg_studio_effect_pan
                                BackgroundStudioLogic.MotionEffect.CYCLE ->
                                    R.string.bg_studio_effect_cycle
                            },
                        ),
                        selected = settings.effect == effect,
                        enabled = settings.motionEnabled,
                        onClick = {
                            BackgroundStudioStore.setEffect(context, effect)
                            refresh()
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (speed in BackgroundStudioLogic.MotionSpeed.entries) {
                    PrismSmallButton(
                        text = stringResource(
                            when (speed) {
                                BackgroundStudioLogic.MotionSpeed.SLOW ->
                                    R.string.bg_studio_speed_slow
                                BackgroundStudioLogic.MotionSpeed.NORMAL ->
                                    R.string.bg_studio_speed_normal
                                BackgroundStudioLogic.MotionSpeed.FAST ->
                                    R.string.bg_studio_speed_fast
                            },
                        ),
                        selected = settings.speed == speed,
                        enabled = settings.motionEnabled,
                        onClick = {
                            BackgroundStudioStore.setSpeed(context, speed)
                            refresh()
                        },
                    )
                }
            }
        }

        // ---- 轮播图片 ----
        SettingsGroup(title = stringResource(R.string.bg_studio_slides_group)) {
            NavRow(
                title = stringResource(R.string.bg_studio_slide_add),
                subtitle = if (mainAsset == null) {
                    stringResource(R.string.bg_studio_slide_need_main)
                } else {
                    stringResource(
                        R.string.bg_studio_slide_count,
                        settings.slides.size,
                        BackgroundStudioLogic.MAX_SLIDES,
                    )
                },
                enabled = mainAsset != null &&
                    settings.slides.size < BackgroundStudioLogic.MAX_SLIDES,
                onClick = { slidePicker.launch("image/*") },
            )
            for ((index, asset) in settings.slides.withIndex()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SlideThumbnail(asset)
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.bg_studio_slide_n, index + 1,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    PrismTextButton(
                        text = stringResource(R.string.common_delete),
                        contentColor = MaterialTheme.colorScheme.error,
                        onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                BackgroundStudioStore.removeSlide(context, asset)
                            }
                            refresh()
                        }
                        },
                    )
                }
            }
            if (settings.slides.isNotEmpty()) {
                NavRow(
                    title = stringResource(R.string.bg_studio_slide_clear),
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                BackgroundStudioStore.clearSlides(context)
                            }
                            refresh()
                        }
                    },
                )
            }
        }

        // ---- 视频背景 ----
        SettingsGroup(title = stringResource(R.string.bg_studio_video_group)) {
            NavRow(
                title = stringResource(R.string.bg_studio_video_pick),
                subtitle = if (settings.videoAsset != null) {
                    stringResource(R.string.bg_studio_video_set)
                } else {
                    stringResource(R.string.bg_studio_video_limits)
                },
                onClick = { videoPicker.launch("video/*") },
            )
            if (settings.videoAsset != null) {
                NavRow(
                    title = stringResource(R.string.bg_studio_video_clear),
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                BackgroundStudioStore.clearVideo(context)
                            }
                            refresh()
                        }
                    },
                )
            }
        }

        // ---- 背景效果：模糊/亮度（写同一决议口） ----
        SettingsGroup(title = stringResource(R.string.bg_studio_effect_group)) {
            HcSliderBlock(
                title = stringResource(R.string.bg_studio_blur),
                value = settings.blurRadiusDp ?: 0f,
                range = 0f..25f,
                startLabel = "",
                endLabel = "",
                onValueChange = { v ->
                    BackgroundStudioStore.setBlurRadiusDp(context, v)
                    refresh()
                },
            )
            HcSliderBlock(
                title = stringResource(R.string.bg_studio_brightness),
                value = (settings.brightness ?: 1f) * 100f,
                range = 0f..200f,
                startLabel = "",
                endLabel = "",
                onValueChange = { v ->
                    BackgroundStudioStore.setBrightness(context, v / 100f)
                    refresh()
                },
            )
        }

        // ---- 镜像延伸 ----
        SettingsGroup(title = stringResource(R.string.bg_studio_mirror_group)) {
            SwitchRow(
                title = stringResource(R.string.bg_studio_mirror_enabled),
                subtitle = stringResource(R.string.bg_studio_mirror_sub),
                checked = settings.mirrorEnabled,
                onCheckedChange = { enabled ->
                    BackgroundStudioStore.setMirrorEnabled(context, enabled)
                    refresh()
                },
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PresetButton(
    text: String,
    modifier: Modifier,
    selected: Boolean,
    onClick: () -> Unit,
) {
    PrismSmallButton(
        text = text,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
    )
}

/**
 * 摆放调整画布：与键盘同宽高比的框，拖动移动、双指缩放，
 * 松手吸附边缘/中线；框外部分压暗显示。预览位图长边采样到
 * 1024 以内，不整张解码。
 */
@Composable
private fun PlacementEditor(
    assetId: String,
    placement: BackgroundStudioLogic.Placement,
    onPlacementChange: (BackgroundStudioLogic.Placement) -> Unit,
) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, assetId) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = UserBackgroundStore.fileFor(context, assetId)
                    ?: return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                )
            }.getOrNull()
        }
    }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val image = bitmap
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.66f)
            .clip(RoundedCornerShape(12.dp))
            .background(prismColors.inset)
            .onSizeChanged { boxSize = it }
            .pointerInput(assetId, boxSize, image) {
                if (image == null || boxSize.width <= 0) return@pointerInput
                val dstW = boxSize.width.toFloat()
                val dstH = boxSize.height.toFloat()
                val srcW = image.width.toFloat()
                val srcH = image.height.toFloat()
                var raw: BackgroundStudioLogic.Frame? = null
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val start = raw ?: BackgroundStudioLogic.place(
                        srcW, srcH, dstW, dstH, placement,
                    )
                    val range = BackgroundStudioLogic.widthRange(
                        srcW, srcH, dstW, dstH,
                    )
                    val width = (start.width * zoom).coerceIn(range)
                    val factor = width / start.width
                    raw = BackgroundStudioLogic.clampFrame(
                        BackgroundStudioLogic.Frame(
                            centroid.x - (centroid.x - start.left) * factor + pan.x,
                            centroid.y - (centroid.y - start.top) * factor + pan.y,
                            width, start.height * factor,
                        ),
                        dstW, dstH,
                    )
                    val snapped = BackgroundStudioLogic.snap(
                        raw!!, dstW, dstH, threshold = 12.dp.toPx(),
                    )
                    onPlacementChange(
                        BackgroundStudioLogic.placementOf(
                            snapped, srcW, srcH, dstW, dstH,
                        ),
                    )
                }
            },
    ) {
        if (image != null && boxSize.width > 0) {
            val dstW = boxSize.width.toFloat()
            val dstH = boxSize.height.toFloat()
            val frame = BackgroundStudioLogic.place(
                image.width.toFloat(), image.height.toFloat(), dstW, dstH, placement,
            )
            Canvas(Modifier.fillMaxSize()) {
                // 框外露出的部分压暗，框内原图。
                drawImage(
                    image.asImageBitmap(),
                    dstOffset = IntOffset(frame.left.roundToInt(), frame.top.roundToInt()),
                    dstSize = IntSize(
                        frame.width.roundToInt(), frame.height.roundToInt(),
                    ),
                    alpha = 0.35f,
                )
                clipRect {
                    drawImage(
                        image.asImageBitmap(),
                        dstOffset = IntOffset(
                            frame.left.roundToInt(), frame.top.roundToInt(),
                        ),
                        dstSize = IntSize(
                            frame.width.roundToInt(), frame.height.roundToInt(),
                        ),
                    )
                }
                drawRect(
                    color = Color.White.copy(alpha = 0.6f),
                    topLeft = Offset.Zero,
                    size = Size(dstW, dstH),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
                )
            }
        }
    }
    Text(
        text = stringResource(R.string.bg_studio_placement_hint),
        style = MaterialTheme.typography.bodySmall,
        color = prismColors.secondaryLabel,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

@Composable
private fun SlideThumbnail(assetId: String) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, assetId) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = UserBackgroundStore.fileFor(context, assetId)
                    ?: return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 256) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                )
            }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 64.dp, height = 40.dp)
                .clip(MaterialTheme.shapes.small)
                .border(
                    1.dp,
                    prismColors.separator,
                    MaterialTheme.shapes.small,
                ),
        )
    } else {
        Box(
            Modifier
                .size(width = 64.dp, height = 40.dp)
                .clip(MaterialTheme.shapes.small)
                .background(prismColors.inset),
        )
    }
}

