// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 跨进程接口只可追加：方法可加在末尾，永不删除、改名、重排，
 * 因为按旧协议版本构建的已安装扩展必须继续工作。本测试把 AIDL 文件
 * 与冻结的方法表比对，任何会悄悄破坏已安装扩展的编辑都会在这里失败。
 *
 * 改这里的一行就是协议版本升级，必须同时升 AddonProtocol 的版本，
 * 并在扩展设置页的说明里记一笔。
 */
class AddonInterfaceStabilityTest {
    private val expected =
        mapOf(
            "IHimeAddonService.aidl" to
                listOf(
                    "negotiate(Bundle)",
                    "openSession(Bundle,IHimeAddonHost)",
                    "disconnect()",
                ),
            "IHimeAddonSession.aidl" to
                listOf(
                    "tools()",
                    "runTextTool(String,String,Bundle)",
                    "cancelRun(String)",
                    "startVoice(String,Bundle)",
                    "stopVoice()",
                    "openPanel(String,Bundle,IHimeAddonPanelHost)",
                    "updatePanelContext(Bundle)",
                    "closePanel()",
                    "close()",
                ),
            "IHimeAddonHost.aidl" to
                listOf(
                    "onToolResults(String,List<String>)",
                    "onToolFailed(String,Bundle)",
                    "onVoiceText(String,boolean)",
                    "onVoiceState(String)",
                    "onWarning(String)",
                ),
            "IHimeAddonPanelHost.aidl" to
                listOf(
                    "onSurfaceReady(SurfacePackage,int,int)",
                    "insertText(Bundle)",
                    "readText(Bundle)",
                    "panelContext()",
                    "requestPanelSize(int,int)",
                    "closePanel()",
                ),
        )

    @Test
    fun everyPublishedInterfaceKeepsItsFrozenMethodTable() {
        val directory = aidlDirectory()
        for ((file, methods) in expected) {
            assertEquals("interface method list changed in " + file, methods, signatures(File(directory, file)))
        }
    }

    @Test
    fun theHostCallbacksStayOneway() {
        val host = File(aidlDirectory(), "IHimeAddonHost.aidl").readText()
        assertTrue(host.contains("oneway interface IHimeAddonHost"))
    }

    @Test
    fun everyAidlFileCarriesTheApacheHeader() {
        for (file in expected.keys) {
            assertTrue(
                file,
                File(aidlDirectory(), file).readText().startsWith("// SPDX-License-Identifier: Apache-2.0"),
            )
        }
    }

    private fun aidlDirectory(): File {
        val direct = File("src/main/aidl/com/jobeen/hime/addon")
        if (direct.isDirectory) return direct
        // 有些 Gradle 配置下单测从根目录跑。
        return File("app/src/main/aidl/com/jobeen/hime/addon")
    }

    private fun signatures(file: File): List<String> {
        val method = Regex("^\\s+(?:oneway\\s+)?([\\w.]+(?:<[\\w.<>, ]+>)?)\\s+(\\w+)\\(([^)]*)\\);\\s*$")
        return file
            .readLines()
            .map { it.substringBefore("//").trimEnd() }
            .mapNotNull { line -> method.find(line) }
            .map { match ->
                val parameters =
                    match.groupValues[3]
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .joinToString(",") { parameter ->
                            parameter
                                .removePrefix("in ")
                                .removePrefix("out ")
                                .removePrefix("inout ")
                                .trim()
                                .substringBeforeLast(' ')
                        }
                match.groupValues[2] + "(" + parameters + ")"
            }
    }
}
