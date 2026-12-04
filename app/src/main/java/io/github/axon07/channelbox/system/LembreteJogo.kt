package io.github.axon07.channelbox.system

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import io.github.axon07.channelbox.MainActivity
import io.github.axon07.channelbox.R

/**
 * ZarkTV: lembrete de jogo com o app fechado. 10 minutos antes do jogo marcado chega uma notificação
 * ("começa em 10 min · toque para assistir"); tocando, o app abre direto no jogo, no canal certo.
 * Com o app aberto o aviso aparece dentro do app (a notificação não é mostrada para não repetir).
 */
object LembreteJogo {
    private const val CANAL = "zarktv_jogos"
    private const val ANTES = 10 * 60_000L

    private fun intencao(ctx: Context, id: String, titulo: String = "", inicio: Long = 0L): PendingIntent {
        val i = Intent(ctx, LembreteJogoReceiver::class.java).setAction("zarktv.lembrete.$id")
            .putExtra("id", id).putExtra("titulo", titulo).putExtra("inicio", inicio)
        return PendingIntent.getBroadcast(ctx, id.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun agendar(ctx: Context, id: String, inicio: Long, titulo: String) = runCatching {
        val quando = inicio - ANTES
        if (quando <= System.currentTimeMillis()) return@runCatching
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = intencao(ctx.applicationContext, id, titulo, inicio)
        if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pi)
        else am.set(AlarmManager.RTC_WAKEUP, quando, pi)
    }

    fun cancelar(ctx: Context, id: String) = runCatching {
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(intencao(ctx.applicationContext, id))
    }

    /** Android 13+: pede a permissão de notificação na primeira vez que o cliente marca um jogo. */
    fun pedirPermissao(ctx: Context) = runCatching {
        if (Build.VERSION.SDK_INT < 33) return@runCatching
        val act = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }
            .firstOrNull { it is android.app.Activity } as? android.app.Activity ?: return@runCatching
        if (act.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            act.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4711)
        }
    }

    internal fun notificar(ctx: Context, id: String, titulo: String) = runCatching {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CANAL, "Lembretes de jogos", NotificationManager.IMPORTANCE_HIGH))
        }
        val abrir = PendingIntent.getActivity(
            ctx, id.hashCode(),
            Intent(ctx, MainActivity::class.java).putExtra("zark_jogo", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_lembrete)
            .setContentTitle("⚽ ${titulo.ifBlank { "Seu jogo" }}")
            .setContentText("Começa em 10 minutos. Toque para assistir no ZarkTV.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(abrir)
            .build()
        nm.notify(id.hashCode(), n)
    }
}

class LembreteJogoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        // Desmarcado depois de agendar, ou o app está na tela (lá o aviso aparece dentro do app).
        if (!io.github.axon07.channelbox.data.ZarkLembretes.tem(ctx, id)) return
        if (MainActivity.onScreen) return
        LembreteJogo.notificar(ctx, id, intent.getStringExtra("titulo").orEmpty())
    }
}
