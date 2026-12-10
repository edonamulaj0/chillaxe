package com.cyphera.chillaxe.policy

import com.cyphera.chillaxe.policy.Bucket.ALLOWED
import com.cyphera.chillaxe.policy.Bucket.BANNED
import com.cyphera.chillaxe.policy.Bucket.HARD_BANNED
import com.cyphera.chillaxe.policy.Bucket.LIMITED
import com.cyphera.chillaxe.policy.Direction.FORBIDDEN
import com.cyphera.chillaxe.policy.Direction.LOOSEN
import com.cyphera.chillaxe.policy.Direction.NO_CHANGE
import com.cyphera.chillaxe.policy.Direction.TIGHTEN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {

    private fun move(from: Bucket, fromLimit: Int?, to: Bucket, toLimit: Int?, pkg: String = "com.example.app") =
        Change.MoveApp(pkg, "App", from, fromLimit, to, toLimit)

    @Test fun everyBucketTransition() {
        // from Allowed
        assertEquals(TIGHTEN, Rules.direction(move(ALLOWED, null, LIMITED, 30)))
        assertEquals(TIGHTEN, Rules.direction(move(ALLOWED, null, BANNED, null)))
        // from Limited
        assertEquals(LOOSEN, Rules.direction(move(LIMITED, 30, ALLOWED, null)))
        assertEquals(TIGHTEN, Rules.direction(move(LIMITED, 30, BANNED, null)))
        assertEquals(TIGHTEN, Rules.direction(move(LIMITED, 30, LIMITED, 15)))
        assertEquals(LOOSEN, Rules.direction(move(LIMITED, 30, LIMITED, 45)))
        assertEquals(NO_CHANGE, Rules.direction(move(LIMITED, 30, LIMITED, 30)))
        // from Banned
        assertEquals(LOOSEN, Rules.direction(move(BANNED, null, ALLOWED, null)))
        assertEquals(LOOSEN, Rules.direction(move(BANNED, null, LIMITED, 5)))
        // no-ops
        assertEquals(NO_CHANGE, Rules.direction(move(ALLOWED, null, ALLOWED, null)))
        assertEquals(NO_CHANGE, Rules.direction(move(BANNED, null, BANNED, null)))
    }

    @Test fun hardBansCanNeverBeLoosenedOrCreated() {
        for (to in listOf(ALLOWED, LIMITED, BANNED)) {
            val limit = if (to == LIMITED) 90 else null
            assertEquals(FORBIDDEN, Rules.direction(move(HARD_BANNED, null, to, limit)))
        }
        // Even if the stored bucket looks loose, a package on the source list can't move.
        assertEquals(FORBIDDEN, Rules.direction(move(BANNED, null, ALLOWED, null, pkg = "com.instagram.android")))
        assertEquals(FORBIDDEN, Rules.direction(move(ALLOWED, null, BANNED, null, pkg = "com.zhiliaoapp.musically")))
        // And nothing is moved into Hard banned from the app.
        assertEquals(FORBIDDEN, Rules.direction(move(ALLOWED, null, HARD_BANNED, null)))
    }

    @Test fun invalidLimitsAreRejected() {
        assertEquals(FORBIDDEN, Rules.direction(move(ALLOWED, null, LIMITED, 7)))
        assertEquals(FORBIDDEN, Rules.direction(move(ALLOWED, null, LIMITED, null)))
        assertEquals(FORBIDDEN, Rules.direction(move(LIMITED, 30, BANNED, 30)))
    }

    @Test fun sites() {
        assertEquals(TIGHTEN, Rules.direction(Change.AddSite("youtube.com")))
        assertEquals(LOOSEN, Rules.direction(Change.RemoveSite("youtube.com")))
        assertEquals(FORBIDDEN, Rules.direction(Change.RemoveSite("instagram.com")))
        assertEquals(FORBIDDEN, Rules.direction(Change.RemoveSite("WWW.Instagram.com.")))
        assertEquals(NO_CHANGE, Rules.direction(Change.AddSite("m.facebook.com")))
    }

    @Test fun passphraseUpdateAndExitAreLoosening() {
        assertEquals(LOOSEN, Rules.direction(Change.ChangePassphrase))
        assertEquals(LOOSEN, Rules.direction(Change.AllowUpdate))
        assertEquals(LOOSEN, Rules.direction(Change.Exit))
    }

    @Test fun describesChangesInPlainSentences() {
        assertEquals(
            "Move Brave from Banned to Limited, 20 minutes a day.",
            Rules.describe(Change.MoveApp("com.brave.browser", "Brave", BANNED, null, LIMITED, 20)),
        )
        assertEquals(
            "Change Anki's limit from 15 to 30 minutes a day.",
            Rules.describe(Change.MoveApp("a", "Anki", LIMITED, 15, LIMITED, 30)),
        )
        assertEquals("Move Games from Limited to Allowed.", Rules.describe(Change.MoveApp("g", "Games", LIMITED, 15, ALLOWED, null)))
    }

    @Test fun reasonNeedsFiftyCharacters() {
        assertFalse(Rules.isReasonLongEnough("too short"))
        assertFalse(Rules.isReasonLongEnough(" ".repeat(60)))
        assertTrue(Rules.isReasonLongEnough("I need Brave for twenty minutes to read the bus timetable."))
    }

    @Test fun ruleAfterMove() {
        assertEquals(AppRule("a", LIMITED, 15), Rules.ruleAfter(Change.MoveApp("a", "A", ALLOWED, null, LIMITED, 15)))
        assertEquals(AppRule("a", BANNED), Rules.ruleAfter(Change.MoveApp("a", "A", LIMITED, 15, BANNED, null)))
    }
}
