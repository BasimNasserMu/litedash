package com.irvingguerra.litedash

import com.irvingguerra.litedash.feature.tpms.TireSample
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneHistoryTest {
    private fun trips(n: Int) = List(n) { PastTrip(start = (it + 1) * 1_000L, end = (it + 1) * 1_000L + 500, meters = 1_000, movingMs = 60_000L) }

    /** Como lo pide Connect (`CarHistory`): desde el inicio del último que recibió, mientras lleguen páginas llenas. */
    @Test
    fun pagingFromTheLastReceivedGetsEveryTrip() {
        val all = trips(700)
        val got = mutableListOf<PastTrip>()
        var since = 0L
        while (true) {
            val page = historyPage(all.filter { it.start > since })
            got += page
            if (page.size < HISTORY_TRIPS) break
            since = page.last().start
        }
        assertEquals(all, got)
    }

    @Test
    fun aPageIsTheOldestFirst() {
        val all = trips(HISTORY_TRIPS + 5)
        assertEquals(all.take(HISTORY_TRIPS), historyPage(all))
        assertEquals(all.take(3), historyPage(all.take(3)))
    }

    @Test
    fun hourlyAveragesEachHourOldestFirst() {
        val hour = 3_600_000L
        val samples = listOf(
            TireSample(atMillis = 2 * hour + 10, kpa = 230f),
            TireSample(atMillis = hour + 10, kpa = 220f),
            TireSample(atMillis = hour + 20, kpa = 221f),
        )
        assertEquals(listOf(3_600L to 220.5, 7_200L to 230.0), hourly(samples))
    }
}
