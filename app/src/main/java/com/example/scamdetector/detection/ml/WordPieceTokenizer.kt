package com.example.scamdetector.detection.ml

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Custom WordPiece Tokenizer for BERT models on Android.
 * Converts raw text into input_ids and attention_mask tensors.
 *
 * Supports configurable max sequence length (default 64 for TinyBERT).
 * Requires a vocab.txt file in the assets folder.
 */
class WordPieceTokenizer(context: Context, vocabFileName: String = "vocab.txt", maxLength: Int = 64) {

    companion object {
        private const val TAG = "WordPieceTokenizer"
        private const val UNK_TOKEN = "[UNK]"
        private const val CLS_TOKEN = "[CLS]"
        private const val SEP_TOKEN = "[SEP]"
    }

    private val vocab = mutableMapOf<String, Int>()
    val maxLen: Int = maxLength
    var isLoaded: Boolean = false
        private set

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
            isLoaded = vocab.isNotEmpty()
            Log.d(TAG, "Loaded vocab: ${vocab.size} tokens, maxLen=$maxLen")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load vocab", e)
            isLoaded = false
        }
    }

    /**
     * Encodes text into (input_ids, attention_mask) as IntArrays.
     * Returns IntArray (not LongArray) since TFLite prefers Int32 tensors.
     */
    fun encode(text: String): Pair<IntArray, IntArray> {
        val tokens = mutableListOf<Int>()

        // Add [CLS]
        tokens.add(vocab[CLS_TOKEN] ?: 101)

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
                    tokens.add(vocab[st] ?: vocab[UNK_TOKEN] ?: 100)
                }
            }
        }

        // Add [SEP]
        tokens.add(vocab[SEP_TOKEN] ?: 102)

        // Pad to maxLen
        val inputIds = IntArray(maxLen) { 0 }
        val attentionMask = IntArray(maxLen) { 0 }

        for (i in tokens.indices) {
            if (i >= maxLen) break
            inputIds[i] = tokens[i]
            attentionMask[i] = 1
        }

        return Pair(inputIds, attentionMask)
    }

    /**
     * Legacy encode returning LongArrays for backward compatibility.
     */
    fun encodeLong(text: String): Pair<LongArray, LongArray> {
        val (ids, mask) = encode(text)
        return Pair(
            LongArray(ids.size) { ids[it].toLong() },
            LongArray(mask.size) { mask[it].toLong() }
        )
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
