// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.image.SkinImageStoreLogic
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class KeyboardSkinAssetNamespaceTest {
    @Test fun installedUserIdsProduceSafeImageLoaderIds() {
        val id = KeyboardSkinStore.assetId("user:bundle-test", "resources/face.png")
        assertEquals("keyboard-skins/757365723a62756e646c652d74657374/resources/face.png", id)
        assertTrue(SkinImageStoreLogic.isSafeAssetId(id))
        assertFalse(SkinImageStoreLogic.isSafeAssetId("user:bundle-test/keyboard-assets/resources/face.png"))
    }

    @Test fun theNamespaceResolvesTheExactPersistedResource() {
        val root = Files.createTempDirectory("keyboard-skin-images").toFile()
        try {
            val expected = java.io.File(KeyboardSkinStore.assetDir(root, "fixture-pack"), "resources/face.png")
            expected.parentFile.mkdirs()
            expected.writeBytes(byteArrayOf(1, 2, 3))
            val id = KeyboardSkinStore.assetId("fixture-pack", "resources/face.png")
            val actual = KeyboardSkinStore.resolveAsset(root, id)
            assertEquals(expected.canonicalFile, actual?.canonicalFile)
            assertArrayEquals(byteArrayOf(1, 2, 3), actual?.readBytes())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun malformedOrEscapingNamespacesDoNotResolve() {
        val root = Files.createTempDirectory("keyboard-skin-invalid").toFile()
        try {
            val prefix = "keyboard-skins/666978747572652d7061636b/"
            for (id in listOf(
                "resources/face.png", "keyboard-skins/1/resources/face.png",
                "keyboard-skins/gg/resources/face.png", "keyboard-skins/2e2e/resources/face.png",
                "keyboard-skins/2f746d70/resources/face.png", prefix + "resources/../secret.png",
                prefix + "resources/face.png/other", prefix + "resources\\face.png",
                prefix + "fonts/font.ttf", prefix + "resources/" + "x".repeat(200) + ".png",
            )) assertNull(id, KeyboardSkinStore.resolveAsset(root, id))
        } finally {
            root.deleteRecursively()
        }
    }
}
