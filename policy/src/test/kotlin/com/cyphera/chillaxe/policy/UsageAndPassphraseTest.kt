package com.cyphera.chillaxe.policy

import com.cyphera.chillaxe.policy.UsageEvent.Type.PAUSED
import com.cyphera.chillaxe.policy.UsageEvent.Type.RESUMED
import java.security.SecureRandom
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageCalculatorTest {
    private val min = 60_000L
    private val day = 1_000_000_000L

    private fun ev(pkg: String, t: Long, type: UsageEvent.Type, act: String = "Main") = UsageEvent(pkg, act, day + t, type)

    @Test fun sumsSessions() {
        val events = listOf(
            ev("a", 1 * min, RESUMED), ev("a", 6 * min, PAUSED),
            ev("a", 10 * min, RESUMED), ev("a", 13 * min, PAUSED),
        )
        val s = UsageCalculator.summarize(events, day, day + 60 * min)
        assertEquals(8 * min, s.foregroundMs["a"])
        assertTrue(s.inForeground.isEmpty())
    }

    @Test fun openSessionCountsUntilNow() {
        val s = UsageCalculator.summarize(listOf(ev("a", 5 * min, RESUMED)), day, day + 12 * min)
        assertEquals(7 * min, s.foregroundMs["a"])
        assertEquals(setOf("a"), s.inForeground)
    }

    @Test fun sessionStartedBeforeMidnightCountsFromMidnight() {
        val s = UsageCalculator.summarize(listOf(ev("a", 4 * min, PAUSED)), day, day + 10 * min)
        assertEquals(4 * min, s.foregroundMs["a"])
    }

    @Test fun overlappingActivitiesCountOnce() {
        val events = listOf(
            ev("a", 0, RESUMED, "One"), ev("a", 2 * min, RESUMED, "Two"),
            ev("a", 3 * min, PAUSED, "One"), ev("a", 5 * min, PAUSED, "Two"),
        )
        assertEquals(5 * min, UsageCalculator.summarize(events, day, day + 10 * min).foregroundMs["a"])
    }

    @Test fun unorderedInputIsSorted() {
        val events = listOf(ev("a", 6 * min, PAUSED), ev("a", 1 * min, RESUMED))
        assertEquals(5 * min, UsageCalculator.summarize(events, day, day + 10 * min).foregroundMs["a"])
    }

    @Test fun midnightResetUsesLocalTime() {
        val zone = ZoneId.of("Europe/Belgrade")
        val now = LocalDateTime.of(2026, 3, 29, 14, 0).atZone(zone).toInstant().toEpochMilli()
        val start = DayClock.startOfDayMs(now, zone)
        val next = DayClock.nextMidnightMs(now, zone)
        assertEquals(LocalDateTime.of(2026, 3, 29, 0, 0).atZone(zone).toInstant().toEpochMilli(), start)
        // The DST change that day makes it 23 hours long.
        assertEquals(23 * 60 * min, next - start)
        assertEquals("2026-03-29", DayClock.dayKey(now, zone))
    }
}

class PassphraseTest {
    private val hasher = PassphraseHasher()

    @Test fun hashAndVerify() {
        val stored = hasher.hash("correct horse battery staple tuba violin moss amber")
        assertTrue(hasher.verify("correct horse battery staple tuba violin moss amber", stored))
        assertTrue(hasher.verify("  correct horse  battery staple tuba violin moss amber ", stored))
        assertFalse(hasher.verify("correct horse battery staple tuba violin moss amben", stored))
        assertFalse(hasher.verify("Correct horse battery staple tuba violin moss amber", stored))
    }

    @Test fun storesIterationsAndRandomSalt() {
        val a = hasher.hash("same passphrase, different salt")
        val b = hasher.hash("same passphrase, different salt")
        assertNotEquals(a, b)
        val parts = a.split(":")
        assertEquals("pbkdf2-sha256", parts[0])
        assertTrue(parts[1].toInt() >= 210_000)
        assertEquals(32, parts[2].length) // 16-byte salt in hex
    }

    @Test fun malformedStoredValuesNeverVerify() {
        for (bad in listOf("", "x", "pbkdf2-sha256:1000:00:00", "pbkdf2-sha256:210000:zz:zz", "md5:1:2:3")) {
            assertFalse(hasher.verify("anything", bad))
        }
    }

    @Test fun refusesWeakIterationCounts() {
        try {
            PassphraseHasher(iterations = 1000)
            throw AssertionError("expected failure")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun generatorAndConfirmation() {
        val words = List(7776) { "word$it" }
        val gen = PassphraseGenerator(words, SecureRandom())
        val phrase = gen.generate()
        assertEquals(8, phrase.size)
        assertTrue(phrase.all { it in words })
        val pos = gen.confirmationPositions()
        assertEquals(3, pos.toSet().size)
        assertTrue(pos.all { it in 0..7 })
        assertEquals(pos.sorted(), pos)
    }

    @Test fun customPassphraseLength() {
        assertFalse(PassphraseGenerator.isCustomLongEnough("short one"))
        assertTrue(PassphraseGenerator.isCustomLongEnough("a long enough sentence here"))
    }

    @Test fun parsesEffFormat() {
        assertEquals(listOf("abacus", "abdomen"), PassphraseGenerator.parseEffList("11111\tabacus\n11112\tabdomen\n\n"))
    }
}

class BackoffTest {
    @Test fun doublesAfterEachMistake() {
        var s = BackoffState()
        val now = 1_000_000L
        s = Backoff.onFailure(s, now)
        assertEquals(30_000L, Backoff.remainingMs(s, now))
        s = Backoff.onFailure(s, now)
        assertEquals(60_000L, Backoff.remainingMs(s, now))
        s = Backoff.onFailure(s, now)
        assertEquals(120_000L, Backoff.remainingMs(s, now))
        assertEquals(0L, Backoff.remainingMs(s, now + 120_000L))
    }

    @Test fun resetsOnSuccessAndCaps() {
        assertEquals(BackoffState(), Backoff.onSuccess())
        assertEquals(Backoff.MAX_MS, Backoff.waitFor(40))
        assertEquals(Backoff.MAX_MS, Backoff.waitFor(Int.MAX_VALUE))
        assertEquals(0L, Backoff.waitFor(0))
    }
}
