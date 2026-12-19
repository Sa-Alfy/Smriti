package dev.smriti.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class Sha256Test {
    @Test
    fun knownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.hash("abc"),
        )
    }

    @Test
    fun streamingMatchesBytes() {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        assertEquals(Sha256.hash(bytes), Sha256.hash(ByteArrayInputStream(bytes)))
    }

    @Test
    fun validity() {
        assertTrue(Sha256.isValid("a".repeat(64)))
        assertFalse(Sha256.isValid("A".repeat(64)))
        assertFalse(Sha256.isValid("a".repeat(63)))
        assertFalse(Sha256.isValid("g".repeat(64)))
    }

    @Test
    fun idempotencyKeyIsDeterministicAndScoped() {
        val sha = "a".repeat(64)
        assertEquals(
            "5b92336ebe6ae253e982d699dec288c2c64488b91f0c9ca2c221648de791d781",
            Sha256.idempotencyKey(sha, "original", "originals"),
        )
        assertTrue(
            Sha256.idempotencyKey(sha, "original", "originals") !=
                Sha256.idempotencyKey(sha, "display", "display"),
        )
    }
}
