package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.CatalogRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The catalog rows Home has already loaded, shared with Curio so the page ranks what the user can
 * already see without fetching anything new. Home writes it; Curio only reads.
 */
@Singleton
class CurioCatalogFeed @Inject constructor() {
    private val _rows = MutableStateFlow<List<CatalogRow>>(emptyList())
    val rows: StateFlow<List<CatalogRow>> = _rows.asStateFlow()

    fun publish(rows: List<CatalogRow>) {
        _rows.value = rows
    }
}
