// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.data.merge.ContactsPermissionGate.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

/** C07 联系人权限门控：已授权直开／没问过弹框／拒绝过讲用途／不再询问给系统设置入口。 */
class ContactsPermissionGateTest {

    @Test fun grantedAllowsDirectly() {
        assertEquals(
            Decision.ALLOW,
            ContactsPermissionGate.decide(
                hasPermission = true, askedBefore = false, permanentlyDenied = false,
            ),
        )
        assertEquals(
            Decision.ALLOW,
            ContactsPermissionGate.decide(
                hasPermission = true, askedBefore = true, permanentlyDenied = true,
            ),
        )
    }

    @Test fun neverAskedRequestsPermission() {
        assertEquals(
            Decision.REQUEST_PERMISSION,
            ContactsPermissionGate.decide(
                hasPermission = false, askedBefore = false, permanentlyDenied = false,
            ),
        )
    }

    @Test fun deniedButAskableShowsRationale() {
        assertEquals(
            Decision.SHOW_RATIONALE,
            ContactsPermissionGate.decide(
                hasPermission = false, askedBefore = true, permanentlyDenied = false,
            ),
        )
    }

    @Test fun permanentlyDeniedShowsSystemSettings() {
        assertEquals(
            Decision.SHOW_DENIED_SETTINGS,
            ContactsPermissionGate.decide(
                hasPermission = false, askedBefore = true, permanentlyDenied = true,
            ),
        )
    }
}
