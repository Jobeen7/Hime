/*
 * SPDX-FileCopyrightText: 2015 - 2024 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.jobeen.hime.mieskin.util

import android.content.Context
import com.jobeen.hime.mieskin.SkinApplication

val appContext: Context get() = SkinApplication.getInstance().directBootAwareContext
