package com.jobeen.hime.base.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** E2：镜像 URL 候选是纯函数，在此钉住；余量检查由 ResumableDownload.requireSpace 承担。 */
class DownloadGuardsTest {

    @Test
    fun mirror_primaryProxy_rewrittenToDomesticMirror() {
        assertEquals(
            "https://gh-proxy.com/https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/x.tar.bz2",
            mirrorDownloadUrl(
                "https://gh-proxy.org/https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/x.tar.bz2",
            ),
        )
    }

    @Test
    fun mirror_directGithub_rewrittenToDomesticMirror() {
        assertEquals(
            "https://gh-proxy.com/https://github.com/amzxyz/RIME-LMDG/releases/download/LTS/wanxiang-lts-zh-hans.gram",
            mirrorDownloadUrl(
                "https://github.com/amzxyz/RIME-LMDG/releases/download/LTS/wanxiang-lts-zh-hans.gram",
            ),
        )
    }

    @Test
    fun mirror_otherShapes_noCandidate() {
        // 已是镜像地址：不来回倒
        assertNull(
            mirrorDownloadUrl(
                "https://gh-proxy.com/https://github.com/k2-fsa/sherpa-onnx/x.tar.bz2",
            ),
        )
        // 非 GitHub 形态：不猜
        assertNull(mirrorDownloadUrl("https://example.com/model.bin"))
        assertNull(mirrorDownloadUrl("http://github.com/k2-fsa/x.tar.bz2"))
        assertNull(mirrorDownloadUrl(""))
        assertNull(mirrorDownloadUrl("https://github.com/"))
        assertNull(mirrorDownloadUrl("https://gh-proxy.org/"))
    }
}
