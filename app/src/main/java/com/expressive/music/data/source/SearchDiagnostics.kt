package com.expressive.music.data.source

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Короткая история поиска по источникам: что ответило, сколько результатов
 * вернуло и на каком шаге сломалось. Показывается прямо в экране поиска и
 * дублируется в Logcat с тегом [TAG].
 */
object SearchDiagnostics {

    const val TAG = "ExpressiveSearch"

    data class Entry(
        val sourceId: String,
        val sourceTitle: String,
        val stage: String,
        val status: String,
        val elapsedMs: Long = 0L,
        val resultCount: Int = 0,
        val message: String? = null,
        val at: Long = System.currentTimeMillis(),
    )

    private const val MAX_ENTRIES = 120

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    fun clear() {
        _entries.value = emptyList()
        Log.d(TAG, "diagnostics cleared")
    }

    fun record(
        sourceId: String,
        sourceTitle: String,
        stage: String,
        status: String,
        elapsedMs: Long = 0L,
        resultCount: Int = 0,
        message: String? = null,
    ) {
        val entry = Entry(
            sourceId = sourceId,
            sourceTitle = sourceTitle,
            stage = stage,
            status = status,
            elapsedMs = elapsedMs,
            resultCount = resultCount,
            message = message?.take(500),
        )
        Log.d(
            TAG,
            "${entry.sourceTitle} [$stage] ${entry.status} " +
                "count=${entry.resultCount} ${entry.elapsedMs}ms" +
                entry.message?.let { " — $it" }.orEmpty(),
        )
        _entries.update { (it + entry).takeLast(MAX_ENTRIES) }
    }

    fun errorText(error: Throwable): String =
        buildString {
            append(error::class.simpleName ?: "Exception")
            error.message?.takeIf { it.isNotBlank() }?.let { append(": ").append(it) }
        }
}
