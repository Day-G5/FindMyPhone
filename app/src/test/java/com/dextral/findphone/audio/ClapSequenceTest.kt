package com.dextral.findphone.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClapSequenceTest {
    @Test fun twoClapsInsideWindowFire() {
        val s = ClapSequence(2)
        assertFalse(s.onClap(1000))
        assertTrue(s.onClap(2400)) // 1400 ms
    }

    @Test fun twoClapsOutsideWindowDoNot() {
        val s = ClapSequence(2)
        assertFalse(s.onClap(1000))
        assertFalse(s.onClap(2600)) // 1600 ms
    }

    @Test fun windowSlidesSoLaterPairStillFires() {
        val s = ClapSequence(2)
        assertFalse(s.onClap(0))
        assertFalse(s.onClap(2000)) // first expired
        assertTrue(s.onClap(2500))
    }

    @Test fun threeClaps() {
        val s = ClapSequence(3)
        assertFalse(s.onClap(0)); assertFalse(s.onClap(500)); assertTrue(s.onClap(1000))
        val t = ClapSequence(3)
        assertFalse(t.onClap(0)); assertFalse(t.onClap(700)); assertFalse(t.onClap(1600)) // 0 expired
    }

    @Test fun doubleDetectionOfSameClapIsIgnored() {
        val s = ClapSequence(2)
        assertFalse(s.onClap(1000))
        assertFalse(s.onClap(1060)) // echo, closer than the minimum gap
        assertTrue(s.onClap(1500))
    }

    @Test fun resetsAfterFiring() {
        val s = ClapSequence(2)
        s.onClap(0); assertTrue(s.onClap(500))
        assertFalse(s.onClap(800)) // starts a fresh sequence
        assertTrue(s.onClap(1200))
    }

    @Test fun resetClearsPending() {
        val s = ClapSequence(2)
        s.onClap(0); s.reset()
        assertFalse(s.onClap(500))
    }
}
