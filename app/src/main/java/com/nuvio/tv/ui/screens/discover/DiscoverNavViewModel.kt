package com.nuvio.tv.ui.screens.discover

import androidx.lifecycle.ViewModel
import com.nuvio.tv.core.discover.DiscoverEngine
import com.nuvio.tv.domain.model.DiscoverPick
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class DiscoverNavViewModel @Inject constructor(
    private val engine: DiscoverEngine
) : ViewModel() {
    fun surprisePick(): DiscoverPick? = engine.pool.value?.picked?.take(SURPRISE_FROM)?.randomOrNull()

    private companion object {
        const val SURPRISE_FROM = 60
    }
}
