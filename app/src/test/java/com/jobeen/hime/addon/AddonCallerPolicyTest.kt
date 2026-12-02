// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * “只有 Hime 能绑定”是策略，不是感觉：release 规则要宿主包名与
 * 钉死的证书同时对上，debug 规则只限可调试的扩展构建。
 */
class AddonCallerPolicyTest {
    private val himeSigner = "aa".repeat(32)
    private val releasePolicy =
        AddonCallerPolicy(
            acceptedHostPackages = setOf(AddonProtocol.HOST_PACKAGE),
            acceptedHostSignerSha256 = setOf(himeSigner),
            allowDebugCallers = false,
        )

    private fun caller(
        packageName: String = AddonProtocol.HOST_PACKAGE,
        signer: String = himeSigner,
    ): CallerFacts =
        CallerFacts(
            uid = 10_000,
            packages = listOf(CallerPackageFacts(packageName, listOf(signer), debuggable = false)),
            addonDebuggable = false,
        )

    @Test
    fun theReleaseKeyboardIsAccepted() {
        val decision = releasePolicy.evaluate(caller())
        assertEquals(CallerDecision.Accepted(verified = true), decision)
    }

    @Test
    fun theCertificateIsCaseInsensitive() {
        val decision = releasePolicy.evaluate(caller(signer = himeSigner.uppercase()))
        assertEquals(CallerDecision.Accepted(verified = true), decision)
    }

    @Test
    fun anotherAppWithTheKeyboardPackageNameIsRejected() {
        val decision = releasePolicy.evaluate(caller(signer = "bb".repeat(32)))
        assertTrue(decision is CallerDecision.Rejected)
    }

    @Test
    fun anotherPackageWithTheRightCertificateIsRejected() {
        val decision = releasePolicy.evaluate(caller(packageName = "com.jobeen.hime.fake"))
        assertTrue(decision is CallerDecision.Rejected)
    }

    @Test
    fun theEmptyDefaultRejectsEveryone() {
        assertTrue(AddonCallerPolicy.DEFAULT.evaluate(caller()) is CallerDecision.Rejected)
    }

    @Test
    fun aDebugAddonMayAcceptUnverifiedCallersButOnlyWhenItSaysSo() {
        val debugPolicy = AddonCallerPolicy(allowDebugCallers = true)
        val debugAddonFacts = caller(packageName = "some.test.host").copy(addonDebuggable = true)
        assertEquals(CallerDecision.Accepted(verified = false), debugPolicy.evaluate(debugAddonFacts))

        val releaseAddonFacts = caller(packageName = "some.test.host").copy(addonDebuggable = false)
        assertTrue(debugPolicy.evaluate(releaseAddonFacts) is CallerDecision.Rejected)
    }

    @Test
    fun aCallerWithSeveralPackagesOnlyNeedsOneMatchingOne() {
        val facts =
            CallerFacts(
                uid = 42,
                packages =
                    listOf(
                        CallerPackageFacts("unrelated.app", listOf("cc".repeat(32)), debuggable = false),
                        CallerPackageFacts(AddonProtocol.HOST_PACKAGE, listOf(himeSigner), debuggable = false),
                    ),
                addonDebuggable = false,
            )
        assertEquals(CallerDecision.Accepted(verified = true), releasePolicy.evaluate(facts))
    }
}
