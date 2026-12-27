package com.nuvio.tv.ui.screens.player

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * Counts the stream's open connections and what each one brings in, for the playback stats overlay.
 *
 * Every range is its own short request, so a request takes the lowest free place while it runs and the next one
 * carries on there: place 1 stays "connection 1" for the whole video.
 */
@UnstableApi
internal class ParallelConnectionMeter(val configured: Int) : TransferListener {

    /** One connection so far: [bytes] is all it has brought in. */
    data class Connection(val open: Boolean, val bytes: Long)

    private val places = mutableListOf<DataSource?>()
    private val bytes = mutableListOf<Long>()

    @Synchronized
    fun connections(): List<Connection> = places.mapIndexed { index, source -> Connection(source != null, bytes[index]) }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    @Synchronized
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        val free = places.indexOf(null)
        if (free >= 0) {
            places[free] = source
        } else {
            places.add(source)
            bytes.add(0L)
        }
    }

    @Synchronized
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        val place = places.indexOfFirst { it === source }
        if (place >= 0) bytes[place] += bytesTransferred.toLong()
    }

    @Synchronized
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        val place = places.indexOfFirst { it === source }
        if (place >= 0) places[place] = null
    }
}
