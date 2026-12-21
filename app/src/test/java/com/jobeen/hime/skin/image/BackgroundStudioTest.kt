// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.image

import com.jobeen.hime.testsupport.FakePrefs
import com.jobeen.hime.testsupport.runWithTempDir
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 背景摆放／动态轮播／视频背景／镜像延伸：纯逻辑＋存储链单测
 * （选择→落盘→解析；渲染层为 View 绘制，靠窗口接线与真机验）。
 */
class BackgroundStudioTest {

    private fun pngBytes(seed: Int = 0): ByteArray {
        val real = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC",
        )
        return real + ByteArray(seed)
    }

    // ---- 摆放 ----

    @Test
    fun `placement encode decode round trip and bad values fall back`() {
        val p = BackgroundStudioLogic.Placement("fit_height", 1f, 0.25f, 0.75f)
        assertEquals(p, BackgroundStudioLogic.Placement.decode(p.encode()))
        assertEquals(
            BackgroundStudioLogic.Placement.DEFAULT,
            BackgroundStudioLogic.Placement.decode(null),
        )
        assertEquals(
            BackgroundStudioLogic.Placement.DEFAULT,
            BackgroundStudioLogic.Placement.decode("bogus,1,0.5,0.5"),
        )
        assertEquals(
            BackgroundStudioLogic.Placement.DEFAULT,
            BackgroundStudioLogic.Placement.decode("cover,NaN,0.5,0.5"),
        )
        val clamped = BackgroundStudioLogic.Placement.decode("cover,99,2,-1")
        assertEquals(BackgroundStudioLogic.Placement.MAX_ZOOM, clamped.zoom)
        assertEquals(1f, clamped.alignX)
        assertEquals(0f, clamped.alignY)
    }

    @Test
    fun `place cover fills and fit_height leaves side gaps`() {
        val cover = BackgroundStudioLogic.place(
            100f, 100f, 400f, 200f, BackgroundStudioLogic.Placement.DEFAULT,
        )
        assertTrue(cover.covers(400f, 200f))
        val fitH = BackgroundStudioLogic.place(
            100f, 100f, 400f, 200f,
            BackgroundStudioLogic.Placement("fit_height", 1f, 0.5f, 0.5f),
        )
        assertEquals(200f, fitH.width)
        assertEquals(200f, fitH.height)
        assertEquals(100f, fitH.left)
        assertFalse(fitH.covers(400f, 200f))
    }

    @Test
    fun `snap aligns edges and placementOf round trips`() {
        val raw = BackgroundStudioLogic.Frame(3f, 0f, 398f, 199f)
        val snapped = BackgroundStudioLogic.snap(raw, 400f, 200f, 12f)
        assertEquals(400f, snapped.width, 0.01f)
        val frame = BackgroundStudioLogic.place(
            200f, 100f, 400f, 200f,
            BackgroundStudioLogic.Placement("cover", 1.5f, 0.25f, 0.5f),
        )
        val back = BackgroundStudioLogic.placementOf(frame, 200f, 100f, 400f, 200f)
        assertEquals("cover", back.fit)
        assertEquals(1.5f, back.zoom, 0.01f)
        assertEquals(0.25f, back.alignX, 0.01f)
    }

    // ---- 动态轨迹与门控 ----

    @Test
    fun `motion transform stays covering and slide index cycles`() {
        for (effect in BackgroundStudioLogic.MotionEffect.entries) {
            var t = 0L
            while (t < 120_000L) {
                val tr = BackgroundStudioLogic.transformAt(effect, t, 18_000L)
                assertTrue(tr.scale >= 1f)
                assertTrue(
                    kotlin.math.abs(tr.shiftX) <= (tr.scale - 1f) / 2f + 0.001f,
                )
                t += 997L
            }
        }
        val cycle = BackgroundStudioLogic.cycleMs(
            BackgroundStudioLogic.MotionEffect.CYCLE, 18_000L,
        )
        assertEquals(54_000L, cycle)
        assertEquals(
            0,
            BackgroundStudioLogic.slideIndex(
                BackgroundStudioLogic.MotionEffect.CYCLE, 0L, 18_000L, 9,
            ),
        )
        assertEquals(
            1,
            BackgroundStudioLogic.slideIndex(
                BackgroundStudioLogic.MotionEffect.CYCLE, cycle, 18_000L, 9,
            ),
        )
        assertEquals(
            0,
            BackgroundStudioLogic.slideIndex(
                BackgroundStudioLogic.MotionEffect.CYCLE, cycle * 9, 18_000L, 9,
            ),
        )
        assertEquals(
            0,
            BackgroundStudioLogic.slideIndex(
                BackgroundStudioLogic.MotionEffect.CYCLE, cycle * 3, 18_000L, 1,
            ),
        )
    }

    @Test
    fun `frame interval adapts between 50 and 400 ms`() {
        val slow = BackgroundStudioLogic.nextFrameIntervalMs(
            BackgroundStudioLogic.MotionEffect.CYCLE, 0L, 30_000L, 1080f, 600f,
        )
        assertTrue(slow in 50L..400L)
        assertEquals(0L, slow % 50L)
        // 渐变段恒 50ms。
        val fade = BackgroundStudioLogic.nextFrameIntervalMs(
            BackgroundStudioLogic.MotionEffect.ZOOM_IN, 18_100L, 18_000L, 1080f, 600f,
        )
        assertEquals(50L, fade)
    }

    @Test
    fun `gate requires enabled visible no power save animations and image`() {
        assertTrue(BackgroundStudioLogic.gateAllows(true, true, false, true, true))
        assertFalse(BackgroundStudioLogic.gateAllows(false, true, false, true, true))
        assertFalse(BackgroundStudioLogic.gateAllows(true, false, false, true, true))
        assertFalse(BackgroundStudioLogic.gateAllows(true, true, true, true, true))
        assertFalse(BackgroundStudioLogic.gateAllows(true, true, false, false, true))
        assertFalse(BackgroundStudioLogic.gateAllows(true, true, false, true, false))
    }

    // ---- 镜像 ----

    @Test
    fun `mirror tiles fill gaps and stay bounded`() {
        val frame = BackgroundStudioLogic.Frame(100f, 0f, 200f, 200f)
        val tiles = BackgroundStudioLogic.mirrorTiles(400f, 200f, frame)
        assertEquals(2, tiles.size)
        assertTrue(tiles.all { it.flipX && !it.flipY })
        assertEquals(
            emptyList<BackgroundStudioLogic.MirrorTile>(),
            BackgroundStudioLogic.mirrorTiles(
                400f, 200f, BackgroundStudioLogic.Frame(0f, 0f, 400f, 200f),
            ),
        )
        // 极小框平铺超上限时回落空（底色），不无界绘制。
        val tiny = BackgroundStudioLogic.mirrorTiles(
            4000f, 2000f, BackgroundStudioLogic.Frame(0f, 0f, 10f, 10f),
        )
        assertTrue(tiny.isEmpty())
    }

    @Test
    fun `outside mirror tiles cover sides and below only when card narrower`() {
        assertTrue(
            BackgroundStudioLogic.outsideMirrorTiles(
                1080f, 600f, 0f, 0f, 1080f, 600f,
            ).isEmpty(),
        )
        val tiles = BackgroundStudioLogic.outsideMirrorTiles(
            1080f, 700f, 140f, 0f, 800f, 600f,
        )
        // 左、右、下、下左、下右共 5 块。
        assertEquals(5, tiles.size)
        assertTrue(tiles.any { it.flipX && it.flipY })
    }

    // ---- 轮播存储链 ----

    @Test
    fun `slides save read back cap at eight and remove deletes file`() =
        runWithTempDir { dir ->
            val prefs = FakePrefs()
            val main = UserBackgroundStore.saveTo(dir, prefs, pngBytes(1))!!
            // 与主图重复拒收。
            assertTrue(
                BackgroundStudioStore.addSlide(dir, prefs, pngBytes(1))
                    is BackgroundStudioStore.SlideResult.Failed,
            )
            val ids = (2..9).map { seed ->
                val result = BackgroundStudioStore.addSlide(dir, prefs, pngBytes(seed))
                assertTrue(result is BackgroundStudioStore.SlideResult.Ok)
                (result as BackgroundStudioStore.SlideResult.Ok).assetId
            }
            assertEquals(8, BackgroundStudioStore.read(prefs, dir).slides.size)
            // 第 9 张（连主图第 10 张）超上限拒收。
            val overflow = BackgroundStudioStore.addSlide(dir, prefs, pngBytes(99))
            assertEquals(
                BackgroundStudioStore.SlideFailure.FULL,
                (overflow as BackgroundStudioStore.SlideResult.Failed).reason,
            )
            // 落盘文件在、解析回读一致。
            assertTrue(File(dir, "assets/${ids[0]}").isFile)
            BackgroundStudioStore.removeSlide(dir, prefs, ids[0])
            assertEquals(7, BackgroundStudioStore.read(prefs, dir).slides.size)
            assertFalse(File(dir, "assets/${ids[0]}").exists())
            // 主图不受轮播删除影响。
            assertEquals(main, UserBackgroundStore.overrideAssetId(prefs, dir))
            BackgroundStudioStore.clearSlides(dir, prefs)
            assertTrue(BackgroundStudioStore.read(prefs, dir).slides.isEmpty())
        }

    @Test
    fun `placement map persists per asset and default removes entry`() =
        runWithTempDir { dir ->
            val prefs = FakePrefs()
            val id = UserBackgroundStore.saveTo(dir, prefs, pngBytes(3))!!
            val placement = BackgroundStudioLogic.Placement("contain", 0.8f, 0.2f, 0.9f)
            BackgroundStudioStore.setPlacement(prefs, id, placement)
            assertEquals(
                placement,
                BackgroundStudioStore.read(prefs, dir).placements[id],
            )
            BackgroundStudioStore.applyPlacementToAll(
                prefs, listOf(id, "user_background/background_abcdef012345.png"), placement,
            )
            assertEquals(2, BackgroundStudioStore.read(prefs, dir).placements.size)
            BackgroundStudioStore.setPlacement(
                prefs, id, BackgroundStudioLogic.Placement.DEFAULT,
            )
            assertNull(BackgroundStudioStore.read(prefs, dir).placements[id])
        }

    @Test
    fun `motion and mirror settings persist with defaults off`() = runWithTempDir { dir ->
        val prefs = FakePrefs()
        val defaults = BackgroundStudioStore.read(prefs, dir)
        assertFalse(defaults.motionEnabled)
        assertFalse(defaults.mirrorEnabled)
        assertEquals(
            BackgroundStudioLogic.MotionEffect.CYCLE, defaults.effect,
        )
        BackgroundStudioStore.setMotionEnabled(prefs, true)
        BackgroundStudioStore.setEffect(
            prefs, BackgroundStudioLogic.MotionEffect.PAN,
        )
        BackgroundStudioStore.setSpeed(prefs, BackgroundStudioLogic.MotionSpeed.FAST)
        BackgroundStudioStore.setMirrorEnabled(prefs, true)
        val read = BackgroundStudioStore.read(prefs, dir)
        assertTrue(read.motionEnabled)
        assertEquals(BackgroundStudioLogic.MotionEffect.PAN, read.effect)
        assertEquals(10_000L, read.speed.shotMs)
        assertTrue(read.mirrorEnabled)
    }

    // ---- 视频 ----

    @Test
    fun `video magic sniff and limits`() {
        val mp4 = ByteArray(16)
        "ftypisom".toByteArray(Charsets.US_ASCII).copyInto(mp4, 4)
        assertEquals("mp4", BackgroundStudioLogic.detectVideoExtension(mp4))
        val mov = ByteArray(16)
        "ftypqt  ".toByteArray(Charsets.US_ASCII).copyInto(mov, 4)
        assertEquals("mov", BackgroundStudioLogic.detectVideoExtension(mov))
        val webm = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(12)
        assertEquals("webm", BackgroundStudioLogic.detectVideoExtension(webm))
        assertNull(BackgroundStudioLogic.detectVideoExtension(ByteArray(16)))
        assertNull(
            BackgroundStudioLogic.validateVideo(1024L, "mp4", 5_000L, 1280, 720),
        )
        assertEquals(
            BackgroundStudioLogic.VideoFailure.OVER_LIMIT,
            BackgroundStudioLogic.validateVideo(
                BackgroundStudioLogic.MAX_VIDEO_BYTES + 1, "mp4", 5_000L, 1280, 720,
            ),
        )
        assertEquals(
            BackgroundStudioLogic.VideoFailure.TOO_LONG,
            BackgroundStudioLogic.validateVideo(1024L, "mp4", 61_000L, 1280, 720),
        )
        assertEquals(
            BackgroundStudioLogic.VideoFailure.TOO_LARGE_PIXELS,
            BackgroundStudioLogic.validateVideo(1024L, "mp4", 5_000L, 3840, 2160),
        )
    }

    @Test
    fun `video save is exclusive with image and clear removes file`() =
        runWithTempDir { dir ->
            val prefs = FakePrefs()
            UserBackgroundStore.saveTo(dir, prefs, pngBytes(5))
            val source = File(dir, "picked.mp4")
            val header = ByteArray(64)
            "ftypisom".toByteArray(Charsets.US_ASCII).copyInto(header, 4)
            source.writeBytes(header)
            val result = BackgroundStudioStore.saveVideo(
                dir, prefs, source, durationMs = 5_000L, width = 1280, height = 720,
            )
            assertTrue(result is BackgroundStudioStore.VideoResult.Ok)
            val assetId = (result as BackgroundStudioStore.VideoResult.Ok).assetId
            assertTrue(BackgroundStudioLogic.isVideoAssetId(assetId))
            assertTrue(File(dir, "assets/$assetId").isFile)
            // 来源互斥：图片覆盖已清。
            assertNull(UserBackgroundStore.overrideAssetId(prefs, dir))
            assertEquals(assetId, BackgroundStudioStore.read(prefs, dir).videoAsset)
            BackgroundStudioStore.clearVideo(dir, prefs)
            assertNull(BackgroundStudioStore.read(prefs, dir).videoAsset)
            assertFalse(File(dir, "assets/$assetId").exists())
        }

    @Test
    fun `video save rejects oversize metadata without touching prefs`() =
        runWithTempDir { dir ->
            val prefs = FakePrefs()
            val source = File(dir, "picked.mp4")
            val header = ByteArray(64)
            "ftypisom".toByteArray(Charsets.US_ASCII).copyInto(header, 4)
            source.writeBytes(header)
            val result = BackgroundStudioStore.saveVideo(
                dir, prefs, source, durationMs = 999_000L, width = 1280, height = 720,
            )
            assertEquals(
                BackgroundStudioLogic.VideoFailure.TOO_LONG,
                (result as BackgroundStudioStore.VideoResult.Failed).reason,
            )
            assertNull(BackgroundStudioStore.read(prefs, dir).videoAsset)
        }
}
