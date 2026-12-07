package com.expressive.music.data.repo

import com.expressive.music.data.db.SearchHistoryDao
import com.expressive.music.data.db.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow

class SearchHistoryRepository(private val dao: SearchHistoryDao) {

    fun observe(limit: Int = 30): Flow<List<SearchHistoryEntity>> = dao.observe(limit)

    suspend fun push(query: String) {
        val value = query.trim()
        if (value.isEmpty()) return
        dao.add(SearchHistoryEntity(query = value))
    }

    suspend fun remove(query: String) = dao.remove(query)

    suspend fun clear() = dao.clear()
}
