package io.github.axon07.channelbox.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import io.github.axon07.channelbox.data.Cofre
import java.io.RandomAccessFile

/**
 * Toca os downloads guardados no "cofre" (arquivo .zkx criptografado com AES-CTR): decifra na hora,
 * pedaço por pedaço, e permite avançar/voltar no filme. Fora do app o arquivo não abre.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class CofreDataSource(private val chave: ByteArray) : BaseDataSource(false) {
    private var arquivo: RandomAccessFile? = null
    private var uri: Uri? = null
    private var posicao = 0L
    private var restante = 0L
    private var iv = ByteArray(16)

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val f = RandomAccessFile(dataSpec.uri.path ?: error("sem caminho"), "r")
        arquivo = f
        f.readFully(iv) // os 16 primeiros bytes do arquivo são o IV
        val tamanho = f.length() - 16
        posicao = dataSpec.position
        restante = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else tamanho - posicao
        f.seek(16 + posicao)
        transferStarted(dataSpec)
        return restante
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (restante == 0L) return C.RESULT_END_OF_INPUT
        val f = arquivo ?: return C.RESULT_END_OF_INPUT
        val n = f.read(buffer, offset, minOf(length.toLong(), restante).toInt())
        if (n < 0) return C.RESULT_END_OF_INPUT
        Cofre.cifrarEm(chave, iv, posicao, buffer, offset, n) // CTR: cifrar e decifrar são a mesma conta
        posicao += n
        restante -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        runCatching { arquivo?.close() }
        arquivo = null
        if (uri != null) transferEnded()
        uri = null
    }

    class Factory(private val chave: ByteArray) : DataSource.Factory {
        override fun createDataSource(): DataSource = CofreDataSource(chave)
    }
}
