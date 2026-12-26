// Tests the order and progress of onboarding steps for each role.
package com.olive.app.ui

import com.olive.app.ui.users.shared.onboarding.OnboardingBranchLayout
import com.olive.app.ui.users.shared.onboarding.OnboardingLeafMinLength
import com.olive.app.ui.users.shared.onboarding.OnboardingOliveHalfWidth
import com.olive.app.ui.users.shared.onboarding.onboardingArch
import com.olive.app.ui.users.shared.onboarding.onboardingBranchAlong
import com.olive.app.ui.users.shared.onboarding.onboardingBranchBend

import org.junit.Assert.*
import org.junit.Test

class OnboardingBranchLayoutTest {
    // Inputs: the values shown below. Expected: every supported flow has ordered steps and stable leaves.
    @Test
    fun everySupportedFlowHasOrderedStepsAndStableLeaves() {
        for (pages in 2..4) {
            val first = OnboardingBranchLayout(pages)
            val second = OnboardingBranchLayout(pages)
            assertEquals(pages, first.naturalStepOffsets.size)
            assertTrue(first.naturalStepOffsets.zipWithNext().all { (a, b) -> b > a })
            assertEquals(pages - 1, first.leafSeeds.size)
            assertEquals(first.leafSeeds, second.leafSeeds)
            assertEquals(first.wanted, second.wanted)
            assertTrue(first.leafSeeds.flatten().flatten().flatMap { listOf(it.front, it.back) }
                .all { it.length >= OnboardingLeafMinLength && it.halfWidth > 0f })
            val steps = first.naturalStepOffsets.map { it + 24f }
            assertEquals(first.placeLeaves(steps), second.placeLeaves(steps))
        }
    }

    // Inputs: every supported flow on narrow to wide phones.
    // Expected: every gap is about equally leafy, every twig has 1 or 2 full-size leaves, and nothing collides.
    @Test
    fun everyGapIsLeafyAndLeavesStayClearOfTheOlives() {
        for (pages in 2..6) for (width in 320..600) {
            val where = "$pages steps at $width"
            val layout = OnboardingBranchLayout(pages)
            val span = width - 72f
            val steps = layout.naturalStepOffsets.map { it / layout.naturalStepOffsets.last() * span + 24f }
            val placed = layout.placeLeaves(steps)
            val perGap = List(pages - 1) { gap -> placed.count { it.gap == gap } }
            assertTrue("A gap has too few leaves for $where: $perGap", perGap.all { it >= 2 })
            assertTrue("Uneven gaps for $where: $perGap", perGap.max() - perGap.min() <= 2)
            perGap.forEachIndexed { gap, count ->
                val spacing = steps[gap + 1] - steps[gap]
                assertTrue("Too many leaves for $where: $perGap", count <= maxOf(4f, spacing / 16f))
            }
            assertTrue(where, placed.groupBy { it.gap to it.twig }.values.all { it.size in 1..2 })
            placed.forEach {
                assertTrue("Tiny leaf for $where", it.lengthDp >= OnboardingLeafMinLength)
                steps.forEachIndexed { index, step ->
                    val oliveSide = if (index % 2 == 0) 1f else -1f
                    if (oliveSide == it.side) assertTrue(
                        where,
                        it.right <= step - OnboardingOliveHalfWidth || it.left >= step + OnboardingOliveHalfWidth
                    )
                }
                val bow = onboardingArch(it.jointXDp / width)
                assertTrue("Leaf touches the branch for $where", it.outline().all { (x, y) ->
                    (y + bow - branchHeight(x, steps, width.toFloat())) * it.side > 1.2f
                })
                placed.filter { other -> other !== it && other.side == it.side }.forEach { other ->
                    if (other.gap == it.gap && other.twig == it.twig) {
                        assertTrue("Twin leaves touch for $where", other.gapTo(it) >= 1f)
                    } else {
                        assertTrue(where, other.left > it.right || other.right < it.left)
                    }
                }
            }
        }
    }

    /** Height of the drawn branch at [x], measured from the middle like the leaves. */
    private fun branchHeight(x: Float, steps: List<Float>, width: Float): Float {
        val gap = steps.zipWithNext().indexOfFirst { (from, to) -> x in from..to }
        if (gap < 0) return onboardingArch(x / width)
        val spacing = steps[gap + 1] - steps[gap]
        var low = 0f
        var high = 1f
        repeat(20) {
            val t = (low + high) / 2
            if (steps[gap] + spacing * onboardingBranchAlong(t) < x) low = t else high = t
        }
        return onboardingArch(x / width) + onboardingBranchBend(gap, low, spacing)
    }
}
