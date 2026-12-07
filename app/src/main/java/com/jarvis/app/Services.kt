package com.jarvis.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Bildirim gosterme yardimcisi (hatirlaticilar ve JARVIS mesajlari). */
object Notif {
    private const val CH = "jarvis"
    fun show(ctx: Context, id: Int, title: String, text: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
            nm.createNotificationChannel(NotificationChannel(CH, "JARVIS", NotificationManager.IMPORTANCE_HIGH))
        }
        val open = PendingIntent.getActivity(ctx, id, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_arc_reactor)
            .setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).build()
        nm.notify(id, n)
    }
}

/** Zamani gelen hatirlaticiyi bildirim olarak gosterir (uygulama kapali olsa da). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        Notif.show(ctx, i.getIntExtra("id", 1), "JARVIS hatırlatıcı", i.getStringExtra("text") ?: "")
    }
}

/** Telefondaki bildirimleri okur (kullanici Bildirim Erisimi izni verirse). */
class JarvisNotifications : NotificationListenerService() {
    companion object { @Volatile var instance: JarvisNotifications? = null }
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }
    fun dump(max: Int): String {
        val list = try { activeNotifications } catch (e: Exception) { null } ?: return "Bildirimler okunamadı."
        if (list.isEmpty()) return "Bekleyen bildirim yok."
        val pm = packageManager
        return list.sortedByDescending { it.postTime }.take(max).joinToString("\n") { sbn ->
            val ex = sbn.notification.extras
            val app = try { pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() } catch (e: Exception) { sbn.packageName }
            val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
            val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            "[$app] $title: $text"
        }
    }
}

/** Ekrani okuma, dokunma, yazma, kaydirma ve sistem tuslari (kullanici Erisilebilirlik izni verirse). */
class JarvisAccessibility : AccessibilityService() {
    companion object { @Volatile var instance: JarvisAccessibility? = null }
    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun global(action: String): Boolean {
        val a = when (action) {
            "geri" -> GLOBAL_ACTION_BACK
            "ana_ekran" -> GLOBAL_ACTION_HOME
            "son_uygulamalar" -> GLOBAL_ACTION_RECENTS
            "bildirim_paneli" -> GLOBAL_ACTION_NOTIFICATIONS
            "hizli_ayarlar" -> GLOBAL_ACTION_QUICK_SETTINGS
            "guc_menusu" -> GLOBAL_ACTION_POWER_DIALOG
            "ekrani_kilitle" -> if (Build.VERSION.SDK_INT >= 28) GLOBAL_ACTION_LOCK_SCREEN else return false
            "ekran_goruntusu" -> if (Build.VERSION.SDK_INT >= 28) GLOBAL_ACTION_TAKE_SCREENSHOT else return false
            else -> return false
        }
        return performGlobalAction(a)
    }

    fun readScreen(): String {
        val root = rootInActiveWindow ?: return "Ekran okunamadı."
        val sb = StringBuilder()
        sb.append("Uygulama: ").append(root.packageName ?: "?").append('\n')
        walk(root, sb, 0)
        return sb.toString().take(5000)
    }

    private fun walk(n: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (n == null || depth > 40 || sb.length > 5000) return
        if (n.isVisibleToUser) {
            val t = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) {
                val kind = when { n.isEditable -> " [yazı alanı]"; n.isClickable -> " [düğme]"; else -> "" }
                sb.append("- ").append(t.take(160)).append(kind).append('\n')
            } else if (n.isEditable) sb.append("- [boş yazı alanı]\n")
        }
        for (i in 0 until n.childCount) walk(n.getChild(i), sb, depth + 1)
    }

    fun clickText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val hits = root.findAccessibilityNodeInfosByText(text)?.filter { it.isVisibleToUser } ?: return false
        if (hits.isEmpty()) return false
        val exact = hits.firstOrNull { (it.text ?: it.contentDescription)?.toString()?.trim().equals(text.trim(), ignoreCase = true) }
        val node = exact ?: hits[0]
        var p: AccessibilityNodeInfo? = node
        var hop = 0
        while (p != null && hop < 6) {
            if (p.isClickable && p.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            p = p.parent; hop++
        }
        val r = Rect(); node.getBoundsInScreen(r)
        return tap(r.exactCenterX(), r.exactCenterY())
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: firstEditable(root, 0) ?: return false
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    private fun firstEditable(n: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (n == null || depth > 40) return null
        if (n.isEditable && n.isVisibleToUser) return n
        for (i in 0 until n.childCount) { val r = firstEditable(n.getChild(i), depth + 1); if (r != null) return r }
        return null
    }

    fun tap(x: Float, y: Float): Boolean {
        val p = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 60)).build()
        return dispatchGesture(g, null, null)
    }

    /** yon: asagi | yukari | sola | saga  (icerigin hareket yonu degil, gormek istenen taraf) */
    fun scroll(dir: String): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat(); val h = dm.heightPixels.toFloat()
        val p = Path()
        when (dir) {
            "yukari" -> { p.moveTo(w / 2, h * 0.3f); p.lineTo(w / 2, h * 0.75f) }
            "sola" -> { p.moveTo(w * 0.2f, h / 2); p.lineTo(w * 0.8f, h / 2) }
            "saga" -> { p.moveTo(w * 0.8f, h / 2); p.lineTo(w * 0.2f, h / 2) }
            else -> { p.moveTo(w / 2, h * 0.75f); p.lineTo(w / 2, h * 0.3f) }
        }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 350)).build()
        return dispatchGesture(g, null, null)
    }
}
