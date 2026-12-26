package com.kare

import android.graphics.Rect
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class HybridTest {
    private val title=Fragment("THE RED",Rect(10,10,110,32),confidence=.96f)
    private val last=Fragment("KEEPER!",Rect(12,38,104,59))

    @Test fun concurrentResultsFillMissingLineWithoutRepeatingText() {
        val first=CompletableDeferred<Unit>()
        val second=CompletableDeferred<Unit>()
        val result=runBlocking {
            withTimeout(5000) {
                together({
                    first.complete(Unit)
                    second.await()
                    listOf(title)
                },{
                    second.complete(Unit)
                    first.await()
                    listOf(Fragment("THE RED",Rect(9,12,112,34)),last)
                })
            }
        }
        assertEquals(listOf(title,last),result)
    }

    @Test fun conflictingAndJoinedResults() {
        val incomplete=Fragment("RED",Rect(76,12,112,33))
        val noisy=title.copy(text="THE R3D",confidence=.5f)
        assertEquals(listOf(title),mergeReadings(listOf(incomplete),listOf(title)))
        assertEquals(listOf(title),mergeReadings(listOf(noisy),listOf(title)))
        val other=Fragment("NO!",Rect(190,12,243,33))
        val joined=Fragment("THE RED NO!",Rect(11,10,243,32))
        assertEquals(listOf(title,other),mergeReadings(listOf(joined),listOf(title,other)))
    }

    @Test fun oneEngineCanFailAndCancellationIsPreserved() {
        assertEquals(listOf(title),runBlocking { together({ error("no model") },{ listOf(title) }) })
        assertEquals(listOf(last),runBlocking { together({ listOf(last) },{ throw UnsatisfiedLinkError() }) })
        assertThrows(CancellationException::class.java) { runBlocking { together({ emptyList() },{ throw CancellationException() }) } }
    }
}
