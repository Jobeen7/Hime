package com.jobeen.hime.ui.screen

/**
 * 关于页联系入口：只用公开信息——Hime GitHub 仓库与 issues 链接，
 * 不写任何私人联系方式（无个人邮箱、无其他联系渠道）。
 * 链接是编译期常量、不含用户输入，调用方直接起浏览器意图打开。
 */
object AboutContact {
    const val REPO_URL = "https://github.com/Jobeen7/Hime"
    const val ISSUES_URL = "https://github.com/Jobeen7/Hime/issues"
}
