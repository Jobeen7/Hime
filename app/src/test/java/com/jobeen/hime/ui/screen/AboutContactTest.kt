package com.jobeen.hime.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** §4-F6：关于页联系入口只用公开信息（Hime GitHub 仓库/issues），不写任何私人联系方式。 */
class AboutContactTest {

    @Test
    fun repoUrl_isPublicHimeRepo() {
        assertEquals("https://github.com/Jobeen7/Hime", AboutContact.REPO_URL)
    }

    @Test
    fun issuesUrl_isIssuesOfSameRepo() {
        assertEquals("https://github.com/Jobeen7/Hime/issues", AboutContact.ISSUES_URL)
        assertTrue(AboutContact.ISSUES_URL.startsWith(AboutContact.REPO_URL + "/"))
    }

    @Test
    fun contactUrls_areHttpsGithubLinks() {
        listOf(AboutContact.REPO_URL, AboutContact.ISSUES_URL).forEach { url ->
            assertTrue(url.startsWith("https://github.com/"))
            assertFalse(url.any { it.isWhitespace() || it.isISOControl() })
        }
    }

    @Test
    fun contactUrls_containNoPrivateContact() {
        // 无个人邮箱、无 mailto、无其他联系渠道。
        listOf(AboutContact.REPO_URL, AboutContact.ISSUES_URL).forEach { url ->
            assertFalse(url.contains("mailto:"))
            assertFalse(url.contains("@"))
        }
    }
}
