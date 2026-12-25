package dev.pocketcode.core.agent

import dev.pocketcode.core.model.ApprovalMode
import dev.pocketcode.core.tools.ToolRisk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ApprovalPolicyTest {
    private val policy = ApprovalPolicy()

    @Test
    fun read_only_never_requires_approval() {
        for (mode in ApprovalMode.values()) {
            for (max in listOf(ToolRisk.WRITE, ToolRisk.SHELL)) {
                assertFalse(policy.requiresApproval(mode, max, ToolRisk.READ_ONLY, "{}"))
            }
        }
    }

    @Test
    fun ask_requires_approval_above_read_only() {
        assertFalse(policy.requiresApproval(ApprovalMode.ASK, ToolRisk.SHELL, ToolRisk.READ_ONLY, "{}"))
        assertTrue(policy.requiresApproval(ApprovalMode.ASK, ToolRisk.SHELL, ToolRisk.WRITE, "{}"))
        assertTrue(policy.requiresApproval(ApprovalMode.ASK, ToolRisk.SHELL, ToolRisk.SHELL, "{}"))
        assertTrue(policy.requiresApproval(ApprovalMode.ASK, ToolRisk.SHELL, ToolRisk.TERMUX_ADMIN, "{}"))
        assertTrue(policy.requiresApproval(ApprovalMode.ASK, ToolRisk.SHELL, ToolRisk.SELF_MODIFY, "{}"))
    }

    @Test
    fun auto_allows_up_to_max_auto_risk() {
        assertFalse(policy.requiresApproval(ApprovalMode.AUTO, ToolRisk.WRITE, ToolRisk.WRITE, "{}"))
        assertTrue(policy.requiresApproval(ApprovalMode.AUTO, ToolRisk.WRITE, ToolRisk.SHELL, "{}"))
        assertFalse(policy.requiresApproval(ApprovalMode.AUTO, ToolRisk.SHELL, ToolRisk.WRITE, "{}"))
        assertFalse(policy.requiresApproval(ApprovalMode.AUTO, ToolRisk.SHELL, ToolRisk.SHELL, "{}"))
    }

    @Test
    fun high_risk_always_requires_approval_in_auto() {
        for (max in ToolRisk.values()) {
            assertTrue(policy.requiresApproval(ApprovalMode.AUTO, max, ToolRisk.TERMUX_ADMIN, "{}"))
            assertTrue(policy.requiresApproval(ApprovalMode.AUTO, max, ToolRisk.SELF_MODIFY, "{}"))
        }
    }

    @Test
    fun pkg_install_is_admin_risk() {
        val install = """{"command":"pkg install git"}"""
        val upgrade = """{"command":"pkg update && pkg upgrade -y"}"""
        val safe = """{"command":"git status"}"""

        assertEquals(ToolRisk.TERMUX_ADMIN, policy.effectiveRisk(ToolRisk.SHELL, install))
        assertEquals(ToolRisk.TERMUX_ADMIN, policy.effectiveRisk(ToolRisk.SHELL, upgrade))
        assertEquals(ToolRisk.SHELL, policy.effectiveRisk(ToolRisk.SHELL, safe))
        assertTrue(policy.requiresApproval(ApprovalMode.AUTO, ToolRisk.SHELL, ToolRisk.SHELL, install))
        assertTrue(policy.requiresApproval(ApprovalMode.AUTO, ToolRisk.SHELL, ToolRisk.SHELL, upgrade))
        assertFalse(policy.requiresApproval(ApprovalMode.AUTO, ToolRisk.SHELL, ToolRisk.SHELL, safe))
    }
}
