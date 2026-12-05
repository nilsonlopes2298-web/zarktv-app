package io.github.axon07.channelbox.data

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File
import java.math.BigInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cofre dos downloads: os filmes baixados ficam no armazenamento do aparelho (pasta "ZarkPlayer")
 * criptografados com AES-CTR e uma chave que só este app tem. Copiados para outro lugar, não abrem.
 */
object Cofre {
    private const val PREFS = "zarktv_cofre"

    /** Chave do aparelho (gerada na primeira vez; fica só na área privada do app). */
    fun chave(ctx: Context): ByteArray {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.getString("k", null)?.let { return android.util.Base64.decode(it, android.util.Base64.NO_WRAP) }
        val k = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        p.edit().putString("k", android.util.Base64.encodeToString(k, android.util.Base64.NO_WRAP)).apply()
        return k
    }

    /** O app pode gravar na pasta pública do aparelho? (Android 11+: "acesso a todos os arquivos"; até o 10: permissão de armazenamento) */
    fun acessoLiberado(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /**
     * Onde guardar: com o acesso liberado, na pasta "ZarkPlayer" do armazenamento do aparelho;
     * sem o acesso, na pasta do app no armazenamento do aparelho (Android/data/…/ZarkPlayer).
     */
    fun pasta(ctx: Context): File {
        val publica = runCatching { File(Environment.getExternalStorageDirectory(), "ZarkPlayer") }.getOrNull()
        val alvo = if (acessoLiberado(ctx) && publica != null) publica
        else ctx.getExternalFilesDir("ZarkPlayer") ?: File(ctx.noBackupFilesDir, "baixados")
        alvo.mkdirs()
        runCatching { File(alvo, ".nomedia").createNewFile() } // não aparece na galeria
        return alvo
    }

    /** Abre a tela do Android para o cliente liberar o armazenamento (Android 11+). Até o 10, a tela pede a permissão. */
    fun pedirAcesso(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val i = android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                android.net.Uri.parse("package:" + ctx.packageName)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(i) }.onFailure {
                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }

    /** Cifra/decifra [n] bytes de [buf] que estão na posição [pos] do vídeo (AES-CTR: a mesma conta nos dois sentidos). */
    fun cifrarEm(chave: ByteArray, iv: ByteArray, pos: Long, buf: ByteArray, off: Int, n: Int) {
        if (n <= 0) return
        val bloco = pos / 16
        val pular = (pos % 16).toInt()
        val contador = BigInteger(1, iv).add(BigInteger.valueOf(bloco)).mod(BigInteger.ONE.shiftLeft(128))
        val ivBytes = contador.toByteArray().let { b -> ByteArray(16).also { d -> val s = maxOf(0, b.size - 16); System.arraycopy(b, s, d, 16 - (b.size - s), b.size - s) } }
        val c = Cipher.getInstance("AES/CTR/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(chave, "AES"), IvParameterSpec(ivBytes))
        if (pular > 0) c.update(ByteArray(pular))
        val saida = c.doFinal(buf, off, n)
        System.arraycopy(saida, 0, buf, off, n)
    }
}
