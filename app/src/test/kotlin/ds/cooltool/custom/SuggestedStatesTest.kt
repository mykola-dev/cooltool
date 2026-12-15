package ds.cooltool.custom

import ds.cooltool.metrics.SuggestedStateWords
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SuggestedStatesTest {
    @Test fun everySuggestedWordHasAResource() {
        SuggestedStateWords.forEach { assertNotNull(it, suggestedStateRes(it)) }
        assertNull(suggestedStateRes("heat"))
    }
}
