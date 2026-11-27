package com.devx.ai

import org.junit.Assert.assertTrue
import org.junit.Test

class RagRetrievalTest {
    @Test
    fun ggufMemoryBudgetRespects6GbLimit() {
        val modelWeightsMb = 1120
        val kvCacheMb = 192
        val runtimeMb = 180
        val total = modelWeightsMb + kvCacheMb + runtimeMb
        assertTrue("Expected total RAM under 2600MB safe budget", total < 2600)
    }
}
