package app.aiview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private fun det(label: String, x: Float, y: Float = 0.2f, score: Float = 0.8f) =
        Detection(label, score, Box(x, y, x + 0.2f, y + 0.2f))

    @Test fun movingObjectKeepsItsNumber() {
        val t = Tracker()
        val id = t.update(listOf(det("cup", 0.1f)), 0).single().id
        for (i in 1..10) assertEquals(id, t.update(listOf(det("cup", 0.1f + i * 0.05f)), i * 100L).single().id)
    }

    @Test fun twoOfTheSameObjectStaySeparate() {
        val t = Tracker()
        val first = t.update(listOf(det("chair", 0.1f), det("chair", 0.6f)), 0).map { it.id }
        val next = t.update(listOf(det("chair", 0.62f), det("chair", 0.12f)), 100)
        assertEquals(first, next.map { it.id })
        assertTrue(next[0].box.left < next[1].box.left)
    }

    @Test fun briefMissSurvivesButLongAbsenceDoesNot() {
        val t = Tracker()
        val id = t.update(listOf(det("dog", 0.3f)), 0).single().id
        assertEquals(id, t.update(emptyList(), 300).single().id)
        assertTrue(t.update(emptyList(), 1000).isEmpty())
    }

    @Test fun weakOneFrameBlipIsNeverShown() {
        val t = Tracker()
        assertTrue(t.update(listOf(det("cat", 0.3f, score = 0.5f)), 0).isEmpty())
        assertTrue(t.update(emptyList(), 100).isEmpty())
        assertTrue(t.update(listOf(det("cat", 0.3f, score = 0.5f)), 200).isEmpty())
    }

    @Test fun oneOddFrameDoesNotRename() {
        val t = Tracker()
        t.update(listOf(det("cup", 0.3f)), 0)
        t.update(listOf(det("cup", 0.3f)), 100)
        val after = t.update(listOf(det("bowl", 0.3f, score = 0.6f)), 200).single()
        assertEquals("cup", after.label)
    }

    @Test fun speaksOnceAndCounts() {
        val a = Announcer()
        val seen = listOf(1 to "person", 2 to "person", 3 to "laptop")
        assertEquals("2 people, laptop", a.next(seen, 0))
        assertNull(a.next(seen, 100))
        assertNull(a.next(seen, 20_000))
        assertNull(a.next(listOf(4 to "person"), 5_000))
        assertEquals("person", a.next(listOf(4 to "person"), 9_000))
    }
}
