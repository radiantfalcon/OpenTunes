package com.opentunes.app.core.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InnerTubeClientPolicyTest {

    private val defaultProfiles = listOf(
        "ANDROID_MUSIC",
        "TVHTML5",
        "ANDROID_VR",
        "ANDROID_VR_LEGACY",
        "IOS",
        "IOS_RECENT"
    )

    @Test
    fun `orderedCandidates keeps default order initially and pins preferredClient on success`() {
        val policy = InnerTubeClientPolicy(cooldownMs = 300_000L)
        val initial = policy.orderedCandidates(defaultProfiles, { it }, nowMs = 1_000L)
        assertEquals(defaultProfiles, initial)
        assertNull(policy.preferredClient.get())

        policy.recordSuccess("TVHTML5")
        assertEquals("TVHTML5", policy.preferredClient.get())

        val afterSuccess = policy.orderedCandidates(defaultProfiles, { it }, nowMs = 2_000L)
        assertEquals(
            listOf("TVHTML5", "ANDROID_MUSIC", "ANDROID_VR", "ANDROID_VR_LEGACY", "IOS", "IOS_RECENT"),
            afterSuccess
        )
    }

    @Test
    fun `http 400 triggers 5 minute stand-down cooldown and clears preferredClient until expired`() {
        val policy = InnerTubeClientPolicy(cooldownMs = 300_000L)
        policy.recordSuccess("ANDROID_MUSIC")

        val stoodDown = policy.recordFailure(
            profileId = "ANDROID_MUSIC",
            httpCode = 400,
            playabilityStatus = null,
            playabilityReason = null,
            nowMs = 10_000L
        )
        assertTrue(stoodDown)
        assertNull(policy.preferredClient.get())
        assertTrue(policy.isCoolingDown("ANDROID_MUSIC", nowMs = 10_000L))

        val duringCooldown = policy.orderedCandidates(defaultProfiles, { it }, nowMs = 309_999L)
        assertFalse(duringCooldown.contains("ANDROID_MUSIC"))
        assertEquals("TVHTML5", duringCooldown.first())

        // Cooldown expires at 10_000 + 300_000 = 310_000
        assertFalse(policy.isCoolingDown("ANDROID_MUSIC", nowMs = 310_000L))
        val afterExpiry = policy.orderedCandidates(defaultProfiles, { it }, nowMs = 310_000L)
        assertTrue(afterExpiry.contains("ANDROID_MUSIC"))
    }

    @Test
    fun `bot check LOGIN_REQUIRED triggers stand-down cooldown`() {
        val policy = InnerTubeClientPolicy(cooldownMs = 300_000L)

        val botCheck1 = policy.recordFailure(
            profileId = "IOS",
            httpCode = 200,
            playabilityStatus = "LOGIN_REQUIRED",
            playabilityReason = "Sign in to confirm you’re not a bot",
            nowMs = 5_000L
        )
        assertTrue(botCheck1)
        assertTrue(policy.isCoolingDown("IOS", nowMs = 6_000L))

        val botCheck2 = policy.recordFailure(
            profileId = "ANDROID_VR",
            httpCode = 200,
            playabilityStatus = "LOGIN_REQUIRED",
            playabilityReason = "",
            nowMs = 5_000L
        )
        assertTrue(botCheck2)
        assertTrue(policy.isCoolingDown("ANDROID_VR", nowMs = 6_000L))
    }

    @Test
    fun `per-video age gate and per-video unplayable do NOT stand down client`() {
        val policy = InnerTubeClientPolicy(cooldownMs = 300_000L)
        policy.recordSuccess("TVHTML5")

        val ageGate1 = policy.recordFailure(
            profileId = "TVHTML5",
            httpCode = 200,
            playabilityStatus = "LOGIN_REQUIRED",
            playabilityReason = "This video may be inappropriate for some users.",
            nowMs = 5_000L
        )
        assertFalse(ageGate1)
        assertFalse(policy.isCoolingDown("TVHTML5", nowMs = 6_000L))
        assertEquals("TVHTML5", policy.preferredClient.get())

        val ageGate2 = policy.recordFailure(
            profileId = "TVHTML5",
            httpCode = 200,
            playabilityStatus = "LOGIN_REQUIRED",
            playabilityReason = "Sign in to confirm your age",
            nowMs = 5_000L
        )
        assertFalse(ageGate2)
        assertFalse(policy.isCoolingDown("TVHTML5", nowMs = 6_000L))

        val unplayable = policy.recordFailure(
            profileId = "TVHTML5",
            httpCode = 200,
            playabilityStatus = "UNPLAYABLE",
            playabilityReason = "Video unavailable",
            nowMs = 5_000L
        )
        assertFalse(unplayable)
        assertFalse(policy.isCoolingDown("TVHTML5", nowMs = 6_000L))
    }
}
