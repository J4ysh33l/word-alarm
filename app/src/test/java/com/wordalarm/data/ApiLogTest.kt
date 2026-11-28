package com.wordalarm.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ApiLogTest {
    @Test fun readsUsageMetadata() {
        val body = """{"usageMetadata":{"promptTokenCount":1200,"candidatesTokenCount":300,"thoughtsTokenCount":450,"totalTokenCount":1950}}"""
        assertArrayEquals(intArrayOf(1200, 300, 450, 1950), ApiLog.tokens(body))
        assertArrayEquals(intArrayOf(0, 0, 0, 0), ApiLog.tokens("not json"))
        assertArrayEquals(intArrayOf(5, 2, 0, 7), ApiLog.tokens("""{"usageMetadata":{"promptTokenCount":5,"candidatesTokenCount":2}}"""))
    }

    @Test fun csvQuotesErrorsWithCommas() {
        val csv = ApiLog.csv(listOf(ApiCall(0, "scoring", "m", 1500, 429, 1, 2, 3, 6, "quota, try later")))
        val row = csv.lines()[1]
        assert(row.endsWith(",scoring,m,1500,429,1,2,3,6,\"quota, try later\"")) { row }
        assertEquals(3, csv.lines().size) // header, row, trailing newline
    }
}
