package com.stash.app

import com.stash.app.data.*
import org.junit.Assert.*
import org.junit.Test

class TimePolicyTest {
    private val now = 1_700_000_000_000L
    @Test fun expiryBoundaries() {
        assertEquals(ExpiryState.FOREVER, TimePolicy.state(null, now))
        assertEquals(ExpiryState.EXPIRED, TimePolicy.state(now, now))
        assertEquals(ExpiryState.EXPIRED, TimePolicy.state(now - 1, now))
        assertEquals(ExpiryState.SOON, TimePolicy.state(now + 1, now))
        assertEquals(ExpiryState.SOON, TimePolicy.state(now + DAY, now))
        assertEquals(ExpiryState.NORMAL, TimePolicy.state(now + DAY + 1, now))
    }
    @Test fun extensionStartsAtLaterInstant() {
        assertEquals(now + DAY, TimePolicy.extend(now - DAY, DAY, now))
        assertEquals(now + 4*DAY, TimePolicy.extend(now + DAY, 3*DAY, now))
        assertEquals(now + DAY, TimePolicy.extend(null, DAY, now))
    }
    @Test fun pinnedDoesNotChangeExpiryClassification() {
        val item = StashItem("id", "title", "body", ItemType.TEXT, now, now, now - 1, true)
        assertEquals(0, TimePolicy.group(item, now))
        assertEquals(ExpiryState.EXPIRED, TimePolicy.state(item.expiresAt, now))
        assertEquals(1, TimePolicy.group(item.copy(isPinned = false), now))
    }
    @Test fun noPrematureExpiryInDisplay() {
        assertTrue(TimePolicy.remaining(now + 1, now).contains("不足1分钟"))
        assertEquals("已到期", TimePolicy.remaining(now, now))
        assertEquals("永久保留", TimePolicy.remaining(null, now))
    }
    @Test fun onlySafeWebLinksAreActionable() {
        assertTrue(LinkParser.isSafe("https://example.com/path?q=1"))
        assertFalse(LinkParser.isSafe("javascript:alert(1)"))
        assertFalse(LinkParser.isSafe("file:///etc/passwd"))
        assertFalse(LinkParser.isSafe("https://user:secret@example.com"))
        assertFalse(LinkParser.isSafe("https://"))
        assertEquals(ItemType.LINK, LinkParser.infer("文章标题\nhttps://example.com/a"))
        assertEquals(ItemType.TEXT, LinkParser.infer("https://a.example/a https://b.example/b"))
        assertEquals("https://example.com/a", LinkParser.links("看看：https://example.com/a。").single())
    }
}
