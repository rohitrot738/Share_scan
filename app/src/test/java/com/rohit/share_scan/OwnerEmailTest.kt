package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerEmailTest {
    private val example = OwnerEmail.hash("some.one@example.com")

    @Test
    fun hashIsSha256OfTheTrimmedLowerCasedEmail() {
        assertTrue(example.matches(Regex("[0-9a-f]{64}")))
        assertEquals(example, OwnerEmail.hash("  Some.One@Example.COM "))
    }

    @Test
    fun matchesOnlyTheEmailWhoseHashIsGiven() {
        assertTrue(OwnerEmail.matches(listOf("Some.One@Example.com"), example))
        assertTrue(OwnerEmail.matches(listOf(null, "other@example.com", " some.one@example.com"), example))
        assertFalse(OwnerEmail.matches(listOf("other@example.com"), example))
        assertFalse(OwnerEmail.matches(listOf(null, ""), example))
        assertFalse(OwnerEmail.matches(emptyList(), example))
    }

    @Test
    fun ownerHashIsAFullSha256() {
        assertTrue(OwnerEmail.OWNER_HASH.matches(Regex("[0-9a-f]{64}")))
        assertFalse(OwnerEmail.matches(listOf("some.one@example.com")))
    }
}
