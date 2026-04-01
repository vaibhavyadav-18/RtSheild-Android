package com.example.scamdetector

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Custom WordPiece Tokenizer for DistilBERT on Android.
 * Converts raw text into input_ids and attention_mask tensors.
 * Requires a vocab.txt file in the assets folder.
 */
class WordPieceTokenizer(context: Context, vocabFileName: String) {
    private val vocab = mutableMapOf<String, Int>()
    private val maxLen = 128
    private val UNK_TOKEN = "[UNK]"
    private val CLS_TOKEN = "[CLS]"
    private val SEP_TOKEN = "[SEP]"

    init {
        try {
            context.assets.open(vocabFileName).use { inputStream ->
                BufferedReader(InputStreamReader(inputStream)).use { reader ->
                    var index = 0
                    while (true) {
                        val line = reader.readLine() ?: break
                        vocab[line] = index++
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Encodes a string into (input_ids, attention_mask)
     */
    fun encode(text: String): Pair<LongArray, LongArray> {
        val tokens = mutableListOf<Long>()
        
        // Add [CLS]
        tokens.add(vocab[CLS_TOKEN]?.toLong() ?: 101L)

        // Basic normalization and splitting
        val words = text.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .trim()
            .split(Regex("\\s+"))

        for (word in words) {
            if (word.isEmpty()) continue
            val subTokens = wordPieceTokenize(word)
            for (st in subTokens) {
                if (tokens.size < maxLen - 1) {
                    tokens.add(vocab[st]?.toLong() ?: vocab[UNK_TOKEN]?.toLong() ?: 100L)
                }
            }
        }
        
        // Add [SEP]
        tokens.add(vocab[SEP_TOKEN]?.toLong() ?: 102L)

        val inputIds = LongArray(maxLen) { 0L }
        val attentionMask = LongArray(maxLen) { 0L }

        for (i in tokens.indices) {
            if (i >= maxLen) break
            inputIds[i] = tokens[i]
            attentionMask[i] = 1L
        }

        return Pair(inputIds, attentionMask)
    }

    private fun wordPieceTokenize(word: String): List<String> {
        val result = mutableListOf<String>()
        var start = 0
        while (start < word.length) {
            var end = word.length
            var curSubstr = ""
            while (start < end) {
                var substr = word.substring(start, end)
                if (start > 0) substr = "##$substr"
                if (vocab.containsKey(substr)) {
                    curSubstr = substr
                    break
                }
                end--
            }
            if (curSubstr.isEmpty()) {
                result.clear()
                result.add(UNK_TOKEN)
                return result
            }
            result.add(curSubstr)
            start = end
        }
        return result
    }
}
