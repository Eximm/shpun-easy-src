package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// SHPUN-PATCH: tests for PerAppPlan (Shpun Easy #62).
class PerAppPlanTest {
    private val self = "online.shpyn.easy"
    private fun plan(on: Boolean, bypass: Boolean, selected: Set<String>, direct: Set<String>) =
        PerAppPlan.plan(self, on, bypass, selected, direct)

    @Test
    fun `nothing set - only ourselves is excluded, as upstream`() {
        assertEquals(PerAppPlan.Plan(emptySet(), setOf(self)), plan(false, false, emptySet(), emptySet()))
    }

    @Test
    fun `direct apps are excluded when upstream per-app is off`() {
        assertEquals(PerAppPlan.Plan(emptySet(), setOf(self, "a", "b")), plan(false, false, setOf("x"), setOf("a", "b")))
    }

    @Test
    fun `bypass mode keeps its list and adds the direct apps`() {
        assertEquals(PerAppPlan.Plan(emptySet(), setOf("x", self, "a")), plan(true, true, setOf("x"), setOf("a")))
    }

    @Test
    fun `proxy mode drops direct apps from the allow list`() {
        assertEquals(PerAppPlan.Plan(setOf("y"), emptySet()), plan(true, false, setOf("x", "y", self), setOf("x")))
    }

    @Test
    fun `proxy mode with every app sent direct reports a conflict`() {
        assertEquals(true, plan(true, false, setOf("x"), setOf("x")).conflict)
    }

    @Test
    fun `our own package in the direct list changes nothing`() {
        assertEquals(PerAppPlan.Plan(emptySet(), setOf(self)), plan(false, false, emptySet(), setOf(self)))
    }
}
