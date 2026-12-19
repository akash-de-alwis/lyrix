package com.aura.music.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * YouTube slows one long download down to roughly real-time speed, but serves
 * small pieces at full speed. (Measured: a 10 MB song took 5 minutes in one go,
 * and about 1 second in 1 MB pieces.)
 *
 * So for YouTube links this asks for the audio one [chunkSize] piece at a time,
 * while telling the player it is one continuous file. The file's total size is
 * written in the link itself ("clen="). Anything else passes straight through.
 */
@UnstableApi
class ChunkedDataSource(
    private val upstream: DataSource,
    private val chunkSize: Long = DEFAULT_CHUNK_SIZE,
) : DataSource {

    private var spec: DataSpec? = null
    private var chunked = false
    private var position = 0L // next byte to read, in the whole file
    private var end = 0L // one past the last byte the player asked for
    private var chunkRemaining = 0L
    private var freshChunk = false

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        val totalLength = dataSpec.uri.takeIf { it.host?.endsWith("googlevideo.com") == true }
            ?.getQueryParameter("clen")?.toLongOrNull()
        if (totalLength == null) {
            chunked = false
            return upstream.open(dataSpec)
        }

        chunked = true
        position = dataSpec.position
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) totalLength else minOf(totalLength, position + dataSpec.length)
        if (position >= end) {
            chunkRemaining = 0
            return 0
        }
        openChunk()
        return end - dataSpec.position
    }

    private fun openChunk() {
        val length = minOf(chunkSize, end - position)
        val opened = upstream.open(spec!!.subrange(position - spec!!.position, length))
        chunkRemaining = if (opened == C.LENGTH_UNSET.toLong()) length else minOf(opened, length)
        freshChunk = true
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!chunked) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        if (position >= end) return C.RESULT_END_OF_INPUT

        if (chunkRemaining == 0L) {
            upstream.close()
            openChunk()
        }
        val read = upstream.read(buffer, offset, minOf(length.toLong(), chunkRemaining).toInt())
        if (read == C.RESULT_END_OF_INPUT) {
            // A brand-new piece that is already empty means the server is misbehaving.
            if (freshChunk) throw java.io.IOException("YouTube sent an empty piece at byte $position of $end")
            // Otherwise the piece just ended early: carry on with a fresh request from where we are.
            chunkRemaining = 0
            return read(buffer, offset, length)
        }
        freshChunk = false
        position += read
        chunkRemaining -= read
        return read
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        spec = null
        upstream.close()
    }

    class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource(upstream.createDataSource())
    }

    companion object {
        /** 1 MB is about a minute of music. */
        const val DEFAULT_CHUNK_SIZE = 1024 * 1024L
    }
}
