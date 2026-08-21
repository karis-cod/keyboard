package com.nimbuskey.ime.keyboard

import com.nimbuskey.ime.keyboard.dictionary.DictionaryProvider
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Production-quality offline prediction engine.
 */
@Singleton
class LocalSuggestionProvider @Inject constructor(
    private val dictionaryProvider: DictionaryProvider
) : SuggestionProvider {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val root = TrieNode()

    private val bigramDictionary = ConcurrentHashMap<String, MutableMap<String, Int>>()
    private val userLearnedFrequencies = ConcurrentHashMap<String, Int>()
    private val topGlobalWords = mutableListOf<WordMatch>()

    // Simple emoji mapping for suggestions
    private val emojiMap = mapOf(
        "happy" to "😊",
        "love" to "❤️",
        "fire" to "🔥",
        "party" to "🎉",
        "sad" to "😢",
        "cool" to "😎",
        "wow" to "😮",
        "lol" to "😂",
        "thanks" to "🙏",
        "yes" to "✅",
        "no" to "❌",
        "sun" to "☀️"
    )

    @Volatile
    private var dictionaryLoaded = false

    init {
        scope.launch {
            loadDictionary()
            dictionaryLoaded = true
        }
    }

    private suspend fun loadDictionary() {
        val entries = dictionaryProvider.loadEntries()
        entries.forEach { entry -> insertWord(entry.word, entry.frequency) }
    }

    override suspend fun getSuggestions(currentWord: String, prevWord: String?): List<String> =
        withContext(Dispatchers.Default) {
            val query = currentWord.lowercase()
            val contextMap = prevWord?.takeIf { it.isNotBlank() }?.let { bigramDictionary[it.lowercase()] }
            val matches = mutableListOf<WordMatch>()

            if (query.isBlank()) {
                contextMap?.forEach { (next, freq) ->
                    matches.add(WordMatch(next, freq + CONTEXT_ONLY_BASE_SCORE))
                }

                if (matches.size < RESULT_LIMIT) {
                    val alreadyIncluded = matches.mapTo(mutableSetOf()) { it.word }
                    val fallbacks = synchronized(topGlobalWords) {
                        topGlobalWords.filter { it.word !in alreadyIncluded }
                            .take(RESULT_LIMIT - matches.size)
                    }
                    matches.addAll(fallbacks)
                }
            } else {
                matches.addAll(searchPrefixOptimized(query))

                if (matches.size < RESULT_LIMIT) {
                    val exclude = matches.mapTo(mutableSetOf()) { it.word }
                    matches.addAll(searchFuzzy(query, exclude))
                }

                if (contextMap != null) {
                    for (index in matches.indices) {
                        val match = matches[index]
                        val contextFrequency = contextMap[match.word] ?: continue
                        matches[index] = match.copy(
                            score = match.score + CONTEXT_BOOST + contextFrequency
                        )
                    }
                }
                
                // Add emoji suggestions if there's a match
                emojiMap[query]?.let { emoji ->
                    matches.add(0, WordMatch(emoji, Int.MAX_VALUE))
                }
                // Also check if any matched word has an associated emoji
                matches.take(RESULT_LIMIT).forEach { match ->
                    emojiMap[match.word]?.let { emoji ->
                        if (matches.none { it.word == emoji }) {
                            matches.add(WordMatch(emoji, match.score + 1))
                        }
                    }
                }
            }

            matches.sortedWith(rankingComparator)
                .distinctBy { it.word }
                .take(RESULT_LIMIT)
                .map { if (it.word.any { c -> Character.isSurrogate(c) }) it.word else applyMatchingCase(currentWord, it.word) }
        }

    private fun insertWord(word: String, frequency: Int) {
        if (word.isBlank()) return
        var curr = root
        val path = ArrayList<TrieNode>(word.length + 1)
        path.add(curr)

        for (char in word) {
            curr = curr.children.getOrPut(char) { TrieNode() }
            path.add(curr)
        }

        curr.isEndOfWord = true
        curr.frequency = maxOf(curr.frequency, frequency)

        val match = WordMatch(word, curr.frequency)
        for (node in path) {
            node.updateSubtreeCache(match)
        }
        updateGlobalTopCandidate(match)
    }

    private fun updateGlobalTopCandidate(match: WordMatch) {
        synchronized(topGlobalWords) {
            val existingIndex = topGlobalWords.indexOfFirst { it.word == match.word }
            when {
                existingIndex != -1 -> {
                    if (topGlobalWords[existingIndex].score < match.score) {
                        topGlobalWords[existingIndex] = match
                    } else {
                        return
                    }
                }
                topGlobalWords.size < GLOBAL_TOP_CAPACITY -> topGlobalWords.add(match)
                else -> {
                    val worstIndex = topGlobalWords.indices.minByOrNull { topGlobalWords[it].score }
                    if (worstIndex == null || topGlobalWords[worstIndex].score >= match.score) return
                    topGlobalWords[worstIndex] = match
                }
            }
            topGlobalWords.sortWith(rankingComparator)
        }
    }

    private fun searchPrefixOptimized(prefix: String): List<WordMatch> {
        var curr = root
        for (char in prefix) {
            curr = curr.children[char] ?: return emptyList()
        }
        return synchronized(curr.bestWords) { curr.bestWords.toList() }
    }

    private fun searchFuzzy(query: String, exclude: Set<String>): List<WordMatch> {
        if (query.isEmpty()) return emptyList()

        val maxEditDistance = when {
            query.length <= 3 -> 1
            query.length <= 7 -> 2
            else -> 3
        }

        val results = mutableListOf<Pair<WordMatch, Int>>()
        val firstRow = IntArray(query.length + 1) { it }
        val wordSoFar = StringBuilder()

        for ((char, child) in root.children) {
            wordSoFar.append(char)
            fuzzySearchRecursive(child, char, query, firstRow, maxEditDistance, wordSoFar, results)
            wordSoFar.deleteCharAt(wordSoFar.length - 1)
        }

        return results
            .asSequence()
            .filter { (match, _) -> match.word !in exclude }
            .sortedWith(
                compareBy<Pair<WordMatch, Int>> { it.second }
                    .thenByDescending { it.first.score }
            )
            .take(RESULT_LIMIT)
            .map { it.first }
            .toList()
    }

    private fun fuzzySearchRecursive(
        node: TrieNode,
        char: Char,
        query: String,
        previousRow: IntArray,
        maxEditDistance: Int,
        wordSoFar: StringBuilder,
        results: MutableList<Pair<WordMatch, Int>>
    ) {
        val columns = query.length + 1
        val currentRow = IntArray(columns)
        currentRow[0] = previousRow[0] + 1

        for (col in 1 until columns) {
            val insertCost = currentRow[col - 1] + 1
            val deleteCost = previousRow[col] + 1
            val substituteCost = previousRow[col - 1] + if (query[col - 1] == char) 0 else 1
            currentRow[col] = minOf(insertCost, deleteCost, substituteCost)
        }

        val distanceHere = currentRow[columns - 1]
        if (distanceHere <= maxEditDistance && node.isEndOfWord) {
            results.add(WordMatch(wordSoFar.toString(), node.frequency) to distanceHere)
        }

        if ((currentRow.minOrNull() ?: Int.MAX_VALUE) <= maxEditDistance) {
            for ((nextChar, nextNode) in node.children) {
                wordSoFar.append(nextChar)
                fuzzySearchRecursive(nextNode, nextChar, query, currentRow, maxEditDistance, wordSoFar, results)
                wordSoFar.deleteCharAt(wordSoFar.length - 1)
            }
        }
    }

    override fun learnWord(word: String) {
        if (word.isBlank() || word.any { Character.isSurrogate(it) }) return
        val key = word.lowercase()
        val boost = (userLearnedFrequencies[key] ?: 0) + USER_LEARN_INCREMENT
        userLearnedFrequencies[key] = boost
        insertWord(key, frequency = boost)
    }

    override fun learnBigram(prev: String, next: String) {
        if (prev.isBlank() || next.isBlank() || next.any { Character.isSurrogate(it) }) return
        val prevKey = prev.lowercase()
        val nextKey = next.lowercase()

        val nextMap = bigramDictionary.getOrPut(prevKey) { ConcurrentHashMap() }
        nextMap[nextKey] = nextMap.getOrDefault(nextKey, 0) + BIGRAM_LEARN_INCREMENT

        learnWord(nextKey)
    }

    private fun applyMatchingCase(input: String, suggestion: String): String {
        return when {
            input.length > 1 && input.all { it.isUpperCase() } -> suggestion.uppercase()
            input.firstOrNull()?.isUpperCase() == true -> suggestion.replaceFirstChar { it.uppercase() }
            else -> suggestion.lowercase()
        }
    }

    private class TrieNode {
        val children = ConcurrentHashMap<Char, TrieNode>()
        var isEndOfWord = false
        var frequency = 0
        val bestWords = mutableListOf<WordMatch>()

        fun updateSubtreeCache(match: WordMatch) {
            synchronized(bestWords) {
                val existing = bestWords.indexOfFirst { it.word == match.word }
                if (existing != -1) {
                    if (bestWords[existing].score < match.score) {
                        bestWords[existing] = match
                    }
                } else {
                    bestWords.add(match)
                }
                bestWords.sortWith(rankingComparator)
                if (bestWords.size > NODE_CACHE_CAPACITY) {
                    bestWords.removeAt(bestWords.size - 1)
                }
            }
        }
    }

    private data class WordMatch(val word: String, val score: Int)

    private companion object {
        const val RESULT_LIMIT = 4
        const val NODE_CACHE_CAPACITY = 6
        const val GLOBAL_TOP_CAPACITY = 10
        const val CONTEXT_ONLY_BASE_SCORE = 2_000
        const val CONTEXT_BOOST = 1_000
        const val USER_LEARN_INCREMENT = 10
        const val BIGRAM_LEARN_INCREMENT = 5

        val rankingComparator: Comparator<WordMatch> =
            compareByDescending<WordMatch> { it.score }
                .thenBy { it.word.length }
                .thenBy { it.word }
    }
}
