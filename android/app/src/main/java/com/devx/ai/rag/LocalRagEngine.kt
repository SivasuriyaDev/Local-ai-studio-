package com.devx.ai.rag

import com.devx.ai.data.KnowledgeEntity
import kotlin.math.ln
import kotlin.math.sqrt

data class RagHit(
    val entry: KnowledgeEntity,
    val score: Double,
    val matchedTerms: List<String>
)

object LocalRagEngine {
    private val TOKEN_REGEX = Regex("[\\p{L}\\p{N}_]+")

    private fun tokenize(text: String): List<String> =
        TOKEN_REGEX.findAll(text.lowercase())
            .map { it.value }
            .filter { it.length >= 2 }
            .toList()

    fun retrieve(query: String, entries: List<KnowledgeEntity>, topK: Int = 3): List<RagHit> {
        val qTokens = tokenize(query)
        if (qTokens.isEmpty() || entries.isEmpty()) return emptyList()

        val docs = entries.map { e ->
            e to tokenize("${e.title} ${e.category} ${e.content}")
        }
        val docCount = docs.size.toDouble()
        val df = mutableMapOf<String, Int>()
        docs.forEach { (_, tokens) ->
            tokens.toSet().forEach { tok -> df[tok] = (df[tok] ?: 0) + 1 }
        }

        fun idf(term: String): Double = ln((docCount + 1.0) / ((df[term] ?: 0) + 1.0)) + 1.0

        val qTf = qTokens.groupingBy { it }.eachCount()
        val qVec = qTf.mapValues { (t, c) -> c * idf(t) }
        val qNorm = sqrt(qVec.values.sumOf { it * it })
        if (qNorm == 0.0) return emptyList()

        return docs.mapNotNull { (entry, tokens) ->
            if (tokens.isEmpty()) return@mapNotNull null
            val dTf = tokens.groupingBy { it }.eachCount()
            val dVec = dTf.mapValues { (t, c) -> c * idf(t) }
            val dNorm = sqrt(dVec.values.sumOf { it * it })
            if (dNorm == 0.0) return@mapNotNull null

            var dot = 0.0
            val matched = mutableListOf<String>()
            qVec.forEach { (term, w) ->
                val dw = dVec[term]
                if (dw != null) {
                    dot += w * dw
                    matched.add(term)
                }
            }
            val score = dot / (qNorm * dNorm)
            if (score > 0.01) RagHit(entry, score, matched.distinct()) else null
        }
            .sortedByDescending { it.score }
            .take(topK)
    }

    fun formatPromptContext(hits: List<RagHit>): String {
        if (hits.isEmpty()) return ""
        val blocks = hits.joinToString("\n\n") { hit ->
            "[Memory: ${hit.entry.title} (${hit.entry.category})]\n${hit.entry.content}"
        }
        return "Local SQLite RAG context (prompt augmentation only, does not retrain weights):\n$blocks"
    }
}
