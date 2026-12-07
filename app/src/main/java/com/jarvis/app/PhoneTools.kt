package com.jarvis.app

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.DownloadManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** JARVIS'in telefon uzerindeki butun yetenekleri. Her arac kisa bir Turkce sonuc metni dondurur. */
class PhoneTools(private val act: MainActivity) {
    private val ctx: Context get() = act
    private val pkgUri get() = Uri.parse("package:" + ctx.packageName)
    private val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR"))

    private fun has(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Izin eksikse pencereyi acar ve aciklama dondurur; tamamsa null. */
    private fun need(vararg p: String): String? {
        val miss = p.filter { !has(it) }
        if (miss.isEmpty()) return null
        act.askPerms(miss.toTypedArray())
        return "IZIN GEREKLI: Ekranda izin penceresi açıldı (" + miss.joinToString { it.substringAfterLast('.') } +
            "). Kullanıcı izin verdikten sonra aynı komut tekrar denenmeli."
    }

    private fun start(i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i); true
    } catch (e: Exception) { false }

    private fun <T> onUi(block: () -> T): T {
        val t = FutureTask(block); act.runOnUiThread(t); return t.get(5, TimeUnit.SECONDS)
    }

    fun run(name: String, a: JSONObject): String = try {
        when (name) {
            "arama_yap" -> call(a.optString("kisi"))
            "sms_gonder" -> sms(a.optString("kisi"), a.optString("metin"))
            "sms_oku" -> readSms(a.optInt("adet", 5))
            "rehber_ara" -> contacts(a.optString("isim"))
            "arama_gecmisi" -> callLog(a.optInt("adet", 8))
            "whatsapp_mesaj" -> whatsapp(a.optString("kisi"), a.optString("metin"))
            "eposta_yaz" -> email(a.optString("alici"), a.optString("konu"), a.optString("metin"))
            "uygulama_ac" -> openApp(a.optString("ad"))
            "uygulama_listele" -> apps().joinToString(", ") { it.first }
            "alarm_kur" -> alarm(a.optInt("saat"), a.optInt("dakika"), a.optString("etiket", "JARVIS"))
            "zamanlayici_kur" -> timer(a.optInt("saniye", 60), a.optString("etiket", "JARVIS"))
            "fener" -> torch(a.optBoolean("ac", true))
            "ses_ayarla" -> volume(a.optInt("yuzde", 50), a.optString("tur", "medya"))
            "zil_modu" -> ringer(a.optString("mod", "normal"))
            "parlaklik_ayarla" -> brightness(a.optInt("yuzde", 50))
            "pil_durumu" -> battery()
            "cihaz_bilgisi" -> device()
            "konum_al" -> location()
            "ag_bilgisi" -> network()
            "titret" -> vibrate(a.optLong("ms", 400))
            "pano_kopyala" -> onUi {
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("JARVIS", a.optString("metin")))
                "Panoya kopyalandı."
            }
            "pano_oku" -> onUi {
                val c = (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
                if (c != null && c.itemCount > 0) c.getItemAt(0).coerceToText(ctx).toString() else "Pano boş."
            }
            "paylas" -> if (start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, a.optString("metin")), "Paylaş"))) "Paylaşım penceresi açıldı." else "Açılamadı."
            "url_ac" -> { var u = a.optString("url"); if (!u.contains("://")) u = "https://$u"; if (start(Intent(Intent.ACTION_VIEW, Uri.parse(u)))) "Açıldı: $u" else "Açılamadı." }
            "web_ara" -> if (start(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, a.optString("sorgu"))) ||
                start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(a.optString("sorgu")))))) "Arama açıldı." else "Açılamadı."
            "youtube_ara" -> if (start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(a.optString("sorgu")))))) "YouTube araması açıldı." else "Açılamadı."
            "yol_tarifi" -> if (start(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(a.optString("hedef"))))) ||
                start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(a.optString("hedef")))))) "Yol tarifi açıldı." else "Harita uygulaması bulunamadı."
            "haritada_goster" -> if (start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(a.optString("yer")))))) "Harita açıldı." else "Harita uygulaması bulunamadı."
            "muzik_kontrol" -> media(a.optString("islem", "oynat_duraklat"))
            "takvim_ekle" -> calendarAdd(a.optString("baslik"), a.optLong("baslangic_ms"), a.optInt("sure_dk", 60), a.optString("yer"))
            "takvim_oku" -> calendarRead(a.optInt("gun", 2))
            "hatirlatici_kur" -> remind(a.optInt("id"), a.optString("metin"), a.optLong("zaman_ms"))
            "hatirlatici_iptal" -> remindCancel(a.optInt("id"))
            "bildirim_goster" -> { val e = if (Build.VERSION.SDK_INT >= 33) need(Manifest.permission.POST_NOTIFICATIONS) else null
                e ?: run { Notif.show(ctx, (System.currentTimeMillis() % 100000).toInt(), a.optString("baslik", "JARVIS"), a.optString("metin")); "Bildirim gösterildi." } }
            "bildirimleri_oku" -> JarvisNotifications.instance?.dump(a.optInt("adet", 12)) ?: run {
                start(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                "IZIN GEREKLI: Bildirim erişimi kapalı. Ayar sayfası açıldı; kullanıcı listeden J.A.R.V.I.S'i açmalı." }
            "ayar_ac" -> settings(a.optString("sayfa"))
            "dosya_listele" -> fileList(a.optString("klasor"))
            "dosya_oku" -> fileRead(a.optString("yol"))
            "dosya_yaz" -> fileWrite(a.optString("yol"), a.optString("icerik"), a.optBoolean("ekle", false))
            "dosya_sil" -> fileOp(a.optString("yol")) { f -> if (f.deleteRecursively()) "Silindi." else "Silinemedi." }
            "klasor_olustur" -> fileOp(a.optString("yol")) { f -> if (f.mkdirs() || f.isDirectory) "Klasör hazır." else "Oluşturulamadı." }
            "dosya_tasi" -> fileOp(a.optString("kaynak")) { f -> val t = resolve(a.optString("hedef")); t.parentFile?.mkdirs(); if (f.renameTo(t)) "Taşındı." else "Taşınamadı." }
            "dosya_kopyala" -> fileOp(a.optString("kaynak")) { f -> val t = resolve(a.optString("hedef")); t.parentFile?.mkdirs(); f.copyRecursively(t, true); "Kopyalandı." }
            "dosya_ara" -> fileSearch(a.optString("ad"))
            "dosya_indir" -> download(a.optString("url"), a.optString("dosya_adi"))
            "http_get" -> httpGet(a.optString("url"))
            "telefon_kontrol" -> control(a.optString("islem"), a.optString("metin"))
            "yetki_durumu" -> act.permStatus()
            else -> "Bilinmeyen araç: $name"
        }
    } catch (e: SecurityException) { "IZIN YOK: ${e.message}" } catch (e: Exception) { "HATA: ${e.javaClass.simpleName}: ${e.message}" }

    // ---------------- kisiler / arama / mesaj ----------------
    private fun findContacts(q: String, max: Int = 8): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val P = ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
        ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(P, ContactsContract.CommonDataKinds.Phone.NUMBER),
            if (q.isBlank()) null else "$P LIKE ?", if (q.isBlank()) null else arrayOf("%$q%"), P)?.use {
            while (it.moveToNext() && out.size < max) out.add((it.getString(0) ?: "") to (it.getString(1) ?: ""))
        }
        return out
    }

    /** Numara ya da rehber adi -> (numara, hata). */
    private fun resolveNumber(s: String): Pair<String?, String> {
        val t = s.trim()
        if (t.isEmpty()) return null to "Kişi ya da numara belirtilmedi."
        if (Regex("^[+\\d][\\d\\s()\\-]{2,}$").matches(t)) return t.replace(Regex("[\\s()\\-]"), "") to ""
        need(Manifest.permission.READ_CONTACTS)?.let { return null to it }
        val list = findContacts(t)
        if (list.isEmpty()) return null to "Rehberde '$t' bulunamadı."
        val names = list.map { it.first }.distinct()
        if (names.size > 1 && names.none { it.equals(t, true) })
            return null to "Birden fazla kişi bulundu: " + names.joinToString(", ") + ". Kullanıcıya hangisi olduğunu sor."
        val pick = list.firstOrNull { it.first.equals(t, true) } ?: list[0]
        return pick.second.replace(Regex("[\\s()\\-]"), "") to pick.first
    }

    private fun call(who: String): String {
        val (num, info) = resolveNumber(who); if (num == null) return info
        need(Manifest.permission.CALL_PHONE)?.let { return it }
        return if (start(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(num))))) "Aranıyor: ${info.ifEmpty { num }} ($num)" else "Arama başlatılamadı."
    }

    private fun sms(who: String, text: String): String {
        if (text.isBlank()) return "Mesaj metni boş."
        val (num, info) = resolveNumber(who); if (num == null) return info
        need(Manifest.permission.SEND_SMS)?.let { return it }
        @Suppress("DEPRECATION")
        val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
        sm.sendMultipartTextMessage(num, null, sm.divideMessage(text), null, null)
        return "SMS gönderildi: ${info.ifEmpty { num }}"
    }

    private fun readSms(n: Int): String {
        need(Manifest.permission.READ_SMS)?.let { return it }
        val sb = StringBuilder()
        ctx.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "body", "date"), null, null, "date DESC")?.use {
            var i = 0
            while (it.moveToNext() && i++ < n.coerceIn(1, 30))
                sb.append(fmt.format(Date(it.getLong(2)))).append(" | ").append(it.getString(0)).append(": ").append((it.getString(1) ?: "").take(300)).append('\n')
        }
        return sb.toString().ifEmpty { "Gelen kutusu boş." }
    }

    private fun contacts(q: String): String {
        need(Manifest.permission.READ_CONTACTS)?.let { return it }
        val l = findContacts(q, 25)
        return if (l.isEmpty()) "Rehberde bulunamadı." else l.joinToString("\n") { "${it.first}: ${it.second}" }
    }

    private fun callLog(n: Int): String {
        need(Manifest.permission.READ_CALL_LOG)?.let { return it }
        val sb = StringBuilder()
        ctx.contentResolver.query(CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION),
            null, null, CallLog.Calls.DATE + " DESC")?.use {
            var i = 0
            while (it.moveToNext() && i++ < n.coerceIn(1, 30)) {
                val type = when (it.getInt(2)) { CallLog.Calls.INCOMING_TYPE -> "gelen"; CallLog.Calls.OUTGOING_TYPE -> "giden"; CallLog.Calls.MISSED_TYPE -> "cevapsız"; else -> "diğer" }
                sb.append(fmt.format(Date(it.getLong(3)))).append(" | ").append(type).append(" | ")
                    .append(it.getString(1) ?: it.getString(0) ?: "?").append(" | ").append(it.getLong(4)).append(" sn\n")
            }
        }
        return sb.toString().ifEmpty { "Arama kaydı yok." }
    }

    private fun whatsapp(who: String, text: String): String {
        val (num0, info) = resolveNumber(who); if (num0 == null) return info
        var num = num0.replace(Regex("\\D"), "")
        if (num.startsWith("00")) num = num.substring(2) else if (num.startsWith("0")) num = "90" + num.substring(1) else if (num.length == 10) num = "90$num"
        val uri = Uri.parse("https://wa.me/$num?text=" + Uri.encode(text))
        val ok = start(Intent(Intent.ACTION_VIEW, uri).setPackage("com.whatsapp")) || start(Intent(Intent.ACTION_VIEW, uri))
        if (!ok) return "WhatsApp açılamadı."
        val acc = JarvisAccessibility.instance ?: return "WhatsApp'ta ${info.ifEmpty { num }} sohbeti mesaj yazılı olarak açıldı. Göndermek için kullanıcı gönder tuşuna basmalı (Erişilebilirlik izni verilirse JARVIS kendisi basar)."
        for (i in 0 until 12) {
            Thread.sleep(500)
            if (acc.clickText("Gönder") || acc.clickText("Send")) return "WhatsApp mesajı gönderildi: ${info.ifEmpty { num }}"
        }
        return "WhatsApp sohbeti açıldı fakat gönder tuşu bulunamadı; kullanıcı elle göndermeli."
    }

    private fun email(to: String, subject: String, body: String): String {
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(to)))
            .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, body)
        return if (start(i)) "E-posta taslağı açıldı; kullanıcı gönder tuşuna basmalı." else "E-posta uygulaması bulunamadı."
    }

    // ---------------- uygulamalar ----------------
    private fun apps(): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0).map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .distinct().sortedBy { it.first.lowercase() }
    }

    private fun openApp(q: String): String {
        val l = apps(); val k = q.trim().lowercase()
        if (k.isEmpty()) return "Uygulama adı belirtilmedi."
        val hit = l.firstOrNull { it.first.lowercase() == k } ?: l.firstOrNull { it.first.lowercase().startsWith(k) }
            ?: l.firstOrNull { it.first.lowercase().contains(k) } ?: l.firstOrNull { it.second.lowercase().contains(k.replace(" ", "")) }
            ?: return "'$q' adlı uygulama bulunamadı. Yüklü uygulamalar: " + l.joinToString(", ") { it.first }.take(1500)
        val li = ctx.packageManager.getLaunchIntentForPackage(hit.second) ?: return "${hit.first} açılamadı."
        return if (start(li)) "${hit.first} açıldı." else "${hit.first} açılamadı."
    }

    // ---------------- saat ----------------
    private fun alarm(h: Int, m: Int, label: String): String {
        val i = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (start(i)) String.format(Locale.US, "Alarm kuruldu: %02d:%02d", h, m) else "Saat uygulaması alarm kurmayı desteklemiyor."
    }

    private fun timer(sec: Int, label: String): String {
        val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, sec.coerceIn(1, 86400))
            .putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (start(i)) "Zamanlayıcı başladı: $sec saniye." else "Saat uygulaması zamanlayıcıyı desteklemiyor."
    }

    private fun remind(id: Int, text: String, whenMs: Long): String {
        if (Build.VERSION.SDK_INT >= 33) need(Manifest.permission.POST_NOTIFICATIONS)?.let { return it }
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(ctx, id, Intent(ctx, ReminderReceiver::class.java).putExtra("id", id).putExtra("text", text),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
        } catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi) }
        return "Hatırlatıcı kuruldu: " + fmt.format(Date(whenMs))
    }

    private fun remindCancel(id: Int): String {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(PendingIntent.getBroadcast(ctx, id, Intent(ctx, ReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        return "Hatırlatıcı iptal edildi."
    }

    // ---------------- donanim ----------------
    private fun torch(on: Boolean): String {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: return "Bu telefonda fener yok."
        cm.setTorchMode(id, on)
        return if (on) "Fener açıldı." else "Fener kapatıldı."
    }

    private fun volume(pct: Int, kind: String): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val s = when (kind) { "zil" -> AudioManager.STREAM_RING; "alarm" -> AudioManager.STREAM_ALARM; "bildirim" -> AudioManager.STREAM_NOTIFICATION
            "arama" -> AudioManager.STREAM_VOICE_CALL; else -> AudioManager.STREAM_MUSIC }
        val max = am.getStreamMaxVolume(s)
        am.setStreamVolume(s, (max * pct.coerceIn(0, 100) / 100.0).toInt(), AudioManager.FLAG_SHOW_UI)
        return "$kind sesi %${pct.coerceIn(0, 100)} yapıldı."
    }

    private fun ringer(mode: String): String {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mode != "normal" && !nm.isNotificationPolicyAccessGranted) {
            start(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return "IZIN GEREKLI: Rahatsız Etmeyin erişimi kapalı. Ayar sayfası açıldı; kullanıcı J.A.R.V.I.S'e izin vermeli."
        }
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.ringerMode = when (mode) { "sessiz" -> AudioManager.RINGER_MODE_SILENT; "titresim" -> AudioManager.RINGER_MODE_VIBRATE; else -> AudioManager.RINGER_MODE_NORMAL }
        return "Zil modu: $mode"
    }

    private fun brightness(pct: Int): String {
        val p = pct.coerceIn(1, 100)
        act.runOnUiThread { val lp = act.window.attributes; lp.screenBrightness = p / 100f; act.window.attributes = lp }
        if (!Settings.System.canWrite(ctx)) {
            start(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkgUri))
            return "Parlaklık yalnızca JARVIS ekranında %$p yapıldı. Tüm telefonda değişmesi için açılan sayfada 'Sistem ayarlarını değiştir' izni verilmeli."
        }
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (p * 255 / 100))
        return "Parlaklık %$p yapıldı."
    }

    private fun battery(): String {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return "Pil bilgisi alınamadı."
        val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        val temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
        return "Pil %$lvl, ${if (charging) "şarj oluyor" else "şarjda değil"}, sıcaklık $temp°C"
    }

    private fun device(): String {
        val st = StatFs(Environment.getDataDirectory().path)
        val free = st.availableBytes / 1e9; val total = st.totalBytes / 1e9
        val mi = ActivityManager.MemoryInfo(); (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return String.format(Locale.US, "%s %s, Android %s. Depolama: %.1f GB boş / %.1f GB. RAM: %.1f GB boş / %.1f GB. %s. %s",
            Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, free, total, mi.availMem / 1e9, mi.totalMem / 1e9, battery(), network())
    }

    private fun network(): String {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val n = cm.activeNetwork ?: return "İnternet bağlantısı yok."
        val caps = cm.getNetworkCapabilities(n) ?: return "İnternet bağlantısı yok."
        val type = when { caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"; caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobil veri"; else -> "diğer" }
        val ip = cm.getLinkProperties(n)?.linkAddresses?.map { it.address.hostAddress ?: "" }?.firstOrNull { it.contains('.') } ?: "?"
        var ssid = ""
        if (type == "Wi-Fi") try {
            @Suppress("DEPRECATION")
            val s = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo?.ssid
            if (s != null && !s.contains("unknown")) ssid = ", ağ adı $s"
        } catch (e: Exception) {}
        return "Bağlantı: $type$ssid, yerel IP $ip, indirme hızı yaklaşık ${caps.linkDownstreamBandwidthKbps / 1000} Mbps"
    }

    private fun location(): String {
        need(Manifest.permission.ACCESS_FINE_LOCATION)?.let { return it }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var best: Location? = null
        for (p in lm.getProviders(true)) {
            val l = try { lm.getLastKnownLocation(p) } catch (e: SecurityException) { null } ?: continue
            if (best == null || l.time > best!!.time) best = l
        }
        if ((best == null || System.currentTimeMillis() - best!!.time > 120000) && Build.VERSION.SDK_INT >= 30) {
            val prov = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull { lm.isProviderEnabled(it) }
            if (prov != null) {
                val latch = CountDownLatch(1)
                lm.getCurrentLocation(prov, null, ctx.mainExecutor) { l -> if (l != null) best = l; latch.countDown() }
                latch.await(12, TimeUnit.SECONDS)
            }
        }
        val l = best ?: return "Konum alınamadı. Telefonun konum servisi açık olmalı."
        var addr = ""
        try {
            @Suppress("DEPRECATION")
            val g = Geocoder(ctx, Locale("tr", "TR")).getFromLocation(l.latitude, l.longitude, 1)
            if (!g.isNullOrEmpty()) addr = ", adres: " + (g[0].getAddressLine(0) ?: "")
        } catch (e: Exception) {}
        return String.format(Locale.US, "Enlem %.5f, boylam %.5f (±%.0f m)%s", l.latitude, l.longitude, l.accuracy, addr)
    }

    private fun vibrate(ms: Long): String {
        @Suppress("DEPRECATION")
        val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        v.vibrate(VibrationEffect.createOneShot(ms.coerceIn(20, 5000), VibrationEffect.DEFAULT_AMPLITUDE))
        return "Titreşim verildi."
    }

    private fun media(op: String): String {
        val code = when (op) { "sonraki" -> KeyEvent.KEYCODE_MEDIA_NEXT; "onceki" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS; "durdur" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "oynat" -> KeyEvent.KEYCODE_MEDIA_PLAY; else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE }
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return "Medya komutu gönderildi: $op"
    }

    // ---------------- takvim ----------------
    private fun calendarAdd(title: String, begin: Long, durMin: Int, place: String): String {
        val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title).putExtra(CalendarContract.Events.EVENT_LOCATION, place)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + durMin * 60000L)
        return if (start(i)) "Takvimde etkinlik ekranı dolduruldu (${fmt.format(Date(begin))}); kullanıcı Kaydet'e basmalı." else "Takvim uygulaması bulunamadı."
    }

    private fun calendarRead(days: Int): String {
        need(Manifest.permission.READ_CALENDAR)?.let { return it }
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath(now.toString()).appendPath((now + days.coerceIn(1, 60) * 86400000L).toString()).build()
        val sb = StringBuilder()
        ctx.contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.EVENT_LOCATION),
            null, null, CalendarContract.Instances.BEGIN + " ASC")?.use {
            var i = 0
            while (it.moveToNext() && i++ < 30) sb.append(fmt.format(Date(it.getLong(1)))).append(" | ").append(it.getString(0) ?: "(başlıksız)")
                .append(if (it.getString(2).isNullOrEmpty()) "" else " @ " + it.getString(2)).append('\n')
        }
        return sb.toString().ifEmpty { "Bu aralıkta takvim etkinliği yok." }
    }

    // ---------------- ayarlar ----------------
    private fun settings(page: String): String {
        val action = when (page) {
            "wifi" -> if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS
            "internet", "mobil_veri" -> if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "konum" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "ekran" -> Settings.ACTION_DISPLAY_SETTINGS
            "ses" -> Settings.ACTION_SOUND_SETTINGS
            "pil" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "depolama" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "uygulamalar" -> Settings.ACTION_APPLICATION_SETTINGS
            "ucak_modu" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "erisilebilirlik" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "bildirim_erisimi" -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            "hotspot" -> Settings.ACTION_WIRELESS_SETTINGS
            "tarih_saat" -> Settings.ACTION_DATE_SETTINGS
            "guvenlik" -> Settings.ACTION_SECURITY_SETTINGS
            "nfc" -> Settings.ACTION_NFC_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return if (start(Intent(action)) || start(Intent(Settings.ACTION_SETTINGS))) "Ayar sayfası açıldı: $page. (Android, uygulamaların Wi-Fi/Bluetooth gibi anahtarları doğrudan değiştirmesine izin vermez; Erişilebilirlik izni varsa telefon_kontrol ile anahtara dokunulabilir.)" else "Ayarlar açılamadı."
    }

    // ---------------- dosyalar ----------------
    private val root: File get() = Environment.getExternalStorageDirectory()

    private fun storageGate(): String? {
        if (Build.VERSION.SDK_INT >= 30) {
            if (Environment.isExternalStorageManager()) return null
            if (!start(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkgUri))) start(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            return "IZIN GEREKLI: 'Tüm dosyalara erişim' kapalı. Ayar sayfası açıldı; kullanıcı izni açtıktan sonra tekrar denenmeli."
        }
        return need(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    private fun resolve(p: String): File {
        val t = p.trim().removePrefix("/sdcard").removePrefix("/storage/emulated/0").trim('/')
        val f = File(root, t).canonicalFile
        if (!f.path.startsWith(root.canonicalPath)) throw IllegalArgumentException("Telefon belleğinin dışına çıkılamaz.")
        return f
    }

    private fun fileOp(p: String, block: (File) -> String): String { storageGate()?.let { return it }; return block(resolve(p)) }

    private fun fileList(p: String): String = fileOp(p) { d ->
        if (!d.isDirectory) return@fileOp "Klasör bulunamadı: ${d.path}"
        val l = d.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: return@fileOp "Klasör okunamadı."
        if (l.isEmpty()) "Klasör boş." else l.take(120).joinToString("\n") { if (it.isDirectory) "[klasör] ${it.name}" else "${it.name} (${it.length() / 1024} KB)" }
    }

    private fun fileRead(p: String): String = fileOp(p) { f ->
        if (!f.isFile) "Dosya bulunamadı." else if (f.length() > 2_000_000) "Dosya metin olarak okumak için çok büyük." else f.readText().take(6000)
    }

    private fun fileWrite(p: String, content: String, append: Boolean): String = fileOp(p) { f ->
        f.parentFile?.mkdirs(); if (append) f.appendText(content) else f.writeText(content); "Yazıldı: ${f.path}"
    }

    private fun fileSearch(q: String): String {
        storageGate()?.let { return it }
        if (q.isBlank()) return "Aranacak ad belirtilmedi."
        val out = ArrayList<String>(); val k = q.lowercase(); val end = System.currentTimeMillis() + 8000
        fun walk(d: File, depth: Int) {
            if (depth > 7 || out.size >= 40 || System.currentTimeMillis() > end) return
            d.listFiles()?.forEach { f ->
                if (f.name.lowercase().contains(k)) out.add(f.path.removePrefix(root.path))
                if (f.isDirectory && !f.name.startsWith(".") && !(depth == 0 && f.name == "Android")) walk(f, depth + 1)
            }
        }
        walk(root, 0)
        return if (out.isEmpty()) "Eşleşen dosya bulunamadı." else out.joinToString("\n")
    }

    private fun download(url: String, name: String): String {
        val u = Uri.parse(url)
        val n = name.ifBlank { u.lastPathSegment ?: "indirilen" }
        val r = DownloadManager.Request(u).setTitle(n)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "JARVIS/$n")
        (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
        return "İndirme başladı: Download/JARVIS/$n"
    }

    private fun httpGet(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 15000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) JARVIS")
        c.setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.5")
        try {
            val code = c.responseCode
            val s = (if (code in 200..299) c.inputStream else c.errorStream) ?: return "HTTP $code"
            val buf = ByteArray(300_000); var n = 0
            s.use { while (n < buf.size) { val r = it.read(buf, n, buf.size - n); if (r <= 0) break; n += r } }
            val t = String(buf, 0, n, Charsets.UTF_8)
            return if (code in 200..299) t else "HTTP $code: " + t.take(300)
        } finally { c.disconnect() }
    }

    // ---------------- ekran kontrolu (erisilebilirlik) ----------------
    private fun control(op: String, text: String): String {
        val acc = JarvisAccessibility.instance ?: run {
            start(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return "IZIN GEREKLI: Erişilebilirlik izni kapalı. Ayar sayfası açıldı; kullanıcı 'Yüklü uygulamalar' altından J.A.R.V.I.S'i açmalı. (Android 13+ 'kısıtlanmış ayar' derse: Ayarlar > Uygulamalar > J.A.R.V.I.S > sağ üst üç nokta > Kısıtlanmış ayarlara izin ver.)"
        }
        return when (op) {
            "ekrani_oku" -> acc.readScreen()
            "dokun" -> if (text.isBlank()) "Dokunulacak yazı belirtilmedi." else if (acc.clickText(text)) { Thread.sleep(700); "'$text' öğesine dokunuldu." } else "Ekranda '$text' bulunamadı. Önce ekrani_oku ile ekrandaki yazılara bak."
            "yaz" -> if (acc.typeText(text)) "Yazıldı." else "Yazı alanı bulunamadı; önce alana dokun."
            "kaydir_asagi" -> if (acc.scroll("asagi")) { Thread.sleep(500); "Aşağı kaydırıldı." } else "Kaydırılamadı."
            "kaydir_yukari" -> if (acc.scroll("yukari")) { Thread.sleep(500); "Yukarı kaydırıldı." } else "Kaydırılamadı."
            "kaydir_sola" -> if (acc.scroll("sola")) "Sola kaydırıldı." else "Kaydırılamadı."
            "kaydir_saga" -> if (acc.scroll("saga")) "Sağa kaydırıldı." else "Kaydırılamadı."
            "jarvise_don" -> if (start(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))) "JARVIS ekranına dönüldü." else "Dönülemedi."
            else -> if (acc.global(op)) { Thread.sleep(500); "Yapıldı: $op" } else "Bu işlem desteklenmiyor: $op"
        }
    }
}
