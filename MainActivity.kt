package com.arnod.arno_link

import android.Manifest
import android.app.Notification
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Vibrator
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.location.Geocoder
import android.location.LocationManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import android.app.Service
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel

@Suppress("DEPRECATION")
class MainActivity : FlutterActivity() {
    private var nid = 100
    private var findPlayer: MediaPlayer? = null
    private fun stopFind() {
        try { findPlayer?.stop() } catch (_: Exception) {}
        try { findPlayer?.release() } catch (_: Exception) {}
        findPlayer = null
        try { (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel() } catch (_: Exception) {}
    }
    private fun startFind() {
        stopFind()
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val mp = MediaPlayer()
            mp.setDataSource(this, uri)
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            mp.isLooping = true
            mp.prepare()
            mp.start()
            findPlayer = mp
        } catch (_: Exception) {}
        try { (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(longArrayOf(0, 700, 400), 0) } catch (_: Exception) {}
    }
    private var wifiCb: ConnectivityManager.NetworkCallback? = null
    private var mirrorIp = "192.168.4.1"
    private var mirrorReply: MethodChannel.Result? = null
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == 7701) {
            val r = mirrorReply; mirrorReply = null
            if (resultCode == RESULT_OK && data != null) {
                val i = Intent(this, MirrorService::class.java).putExtra("code", resultCode).putExtra("ip", mirrorIp).putExtra("data", data)
                try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i); r?.success(true) } catch (e: Exception) { r?.success(false) }
            } else r?.success(false)
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        EventChannel(flutterEngine.dartExecutor.binaryMessenger, "arno/notifs").setStreamHandler(object : EventChannel.StreamHandler {
            override fun onListen(args: Any?, events: EventChannel.EventSink?) { NotifService.sink = events }
            override fun onCancel(args: Any?) { NotifService.sink = null }
        })
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "arno/native").setMethodCallHandler { call, result ->
            when (call.method) {
                "media" -> {
                    val code = when (call.argument<String>("key")) {
                        "pp" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                        "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                        "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        else -> 0
                    }
                    if (code != 0) {
                        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                    }
                    result.success(true)
                }
                "notify" -> {
                    val title = call.argument<String>("title") ?: "Desk Buddy"
                    val body = call.argument<String>("body") ?: ""
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    val b: Notification.Builder
                    if (Build.VERSION.SDK_INT >= 26) {
                        val ch = NotificationChannel("arno_buddy", "Desk Buddy", NotificationManager.IMPORTANCE_HIGH)
                        nm.createNotificationChannel(ch)
                        b = Notification.Builder(this, "arno_buddy")
                    } else {
                        b = Notification.Builder(this)
                    }
                    b.setSmallIcon(applicationInfo.icon).setContentTitle(title).setContentText(body)
                        .setStyle(Notification.BigTextStyle().bigText(body)).setAutoCancel(true)
                    nm.notify(nid++, b.build())
                    result.success(true)
                }
                "mirrorStart" -> {
                    mirrorIp = call.argument<String>("ip") ?: "192.168.4.1"
                    try {
                        mirrorReply = result
                        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                        startActivityForResult(mpm.createScreenCaptureIntent(), 7701)
                    } catch (e: Exception) { mirrorReply = null; result.success(false) }
                }
                "mirrorStop" -> { try { stopService(Intent(this, MirrorService::class.java)) } catch (_: Exception) {}; result.success(true) }
                "findStart" -> { startFind(); result.success(true) }
                "findStop" -> { stopFind(); result.success(true) }
                "listenerEnabled" -> {
                    val en = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
                    result.success(en.contains(packageName))
                }
                "openListener" -> {
                    val i = Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(i)
                    result.success(true)
                }
                "openUrl" -> {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(call.argument<String>("url") ?: "http://192.168.4.1"))
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(i)
                    result.success(true)
                }
                "bindWifi" -> {
                    val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                    val on = call.argument<Boolean>("on") ?: false
                    try {
                        wifiCb?.let { cm.unregisterNetworkCallback(it) }
                    } catch (e: Exception) { }
                    wifiCb = null
                    if (on) {
                        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
                        val cb = object : ConnectivityManager.NetworkCallback() {
                            override fun onAvailable(network: Network) { cm.bindProcessToNetwork(network) }
                        }
                        wifiCb = cb
                        try { cm.requestNetwork(req, cb) } catch (e: Exception) { }
                    } else {
                        try { cm.bindProcessToNetwork(null) } catch (e: Exception) { }
                    }
                    result.success(true)
                }
                "openApp" -> {
                    val q = (call.argument<String>("name") ?: "").lowercase().trim()
                    var best: String? = null
                    try {
                        val pm = packageManager
                        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                        for (ri in list) {
                            val lbl = ri.loadLabel(pm).toString().lowercase()
                            if (lbl == q) { best = ri.activityInfo.packageName; break }
                            if (best == null && q.isNotEmpty() && (lbl.contains(q) || q.contains(lbl))) best = ri.activityInfo.packageName
                        }
                        val li = if (best != null) pm.getLaunchIntentForPackage(best!!) else null
                        if (li != null) { li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(li); result.success(true) } else result.success(false)
                    } catch (e: Exception) { result.success(false) }
                }
                "getLocation" -> {
                    try {
                        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                        var bLat = 0.0; var bLon = 0.0; var bTime = -1L
                        for (p in lm.getProviders(true)) {
                            val l = lm.getLastKnownLocation(p)
                            if (l != null && l.time > bTime) { bLat = l.latitude; bLon = l.longitude; bTime = l.time }
                        }
                        if (bTime < 0) { result.success(null) } else {
                            var name = ""
                            try {
                                val a = Geocoder(this).getFromLocation(bLat, bLon, 1)
                                if (a != null && a.isNotEmpty()) name = a[0].locality ?: a[0].subAdminArea ?: ""
                            } catch (e: Exception) { }
                            result.success("$bLat|$bLon|$name")
                        }
                    } catch (e: Exception) { result.success(null) }
                }
                "openOverlay" -> {
                    val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName))
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(i)
                    result.success(true)
                }
                "joinWifi" -> {
                    val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                    try { wifiCb?.let { cm.unregisterNetworkCallback(it) } } catch (e: Exception) { }
                    wifiCb = null
                    if (Build.VERSION.SDK_INT < 29) { result.success(false) } else {
                        val spec = WifiNetworkSpecifier.Builder().setSsid(call.argument<String>("ssid") ?: "").setWpa2Passphrase(call.argument<String>("pass") ?: "").build()
                        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(spec).build()
                        var replied = false
                        val cb = object : ConnectivityManager.NetworkCallback() {
                            override fun onAvailable(network: Network) {
                                cm.bindProcessToNetwork(network)
                                if (!replied) { replied = true; runOnUiThread { result.success(true) } }
                            }
                            override fun onUnavailable() { if (!replied) { replied = true; runOnUiThread { result.success(false) } } }
                        }
                        wifiCb = cb
                        try { cm.requestNetwork(req, cb, 30000) } catch (e: Exception) { if (!replied) { replied = true; result.success(false) } }
                    }
                }
                else -> result.notImplemented()
            }
        }
    }
}


// Screen mirror: captures the phone screen (YouTube / Shorts), turns it into a 128x64 dithered 1-bit picture
// in SSD1306 page format and sends 1 UDP packet (1024 bytes) per frame to the Desk Buddy, port 4210.
class MirrorService : Service() {
    private var proj: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var ir: ImageReader? = null
    private var th: HandlerThread? = null
    private var sock: DatagramSocket? = null
    private var addr: InetAddress? = null
    private var lastSent = 0L
    private val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        val ch = "arno_mirror"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(ch, "Mirror to Desk Buddy", NotificationManager.IMPORTANCE_LOW))
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, ch) else Notification.Builder(this))
            .setContentTitle("Arno Link").setContentText("Mirroring the screen to your Desk Buddy").setSmallIcon(android.R.drawable.ic_media_play).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(77, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(77, n)
        } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }
        val code = intent.getIntExtra("code", 0)
        @Suppress("DEPRECATION") val data = intent.getParcelableExtra<Intent>("data")
        val ip = intent.getStringExtra("ip") ?: "192.168.4.1"
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        try {
            addr = InetAddress.getByName(ip); sock = DatagramSocket()
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val p = mpm.getMediaProjection(code, data)
            if (p == null) { stopSelf(); return START_NOT_STICKY }
            proj = p
            val t = HandlerThread("mirror"); t.start(); th = t; val h = Handler(t.looper)
            p.registerCallback(object : MediaProjection.Callback() { override fun onStop() { stopSelf() } }, h)
            val dm = DisplayMetrics(); @Suppress("DEPRECATION") (getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(dm)
            val sw = dm.widthPixels; val sh = dm.heightPixels
            val w = 320; val hh = (320.0 * sh / sw).toInt().coerceIn(120, 720)
            val reader = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 2); ir = reader
            vd = p.createVirtualDisplay("arno", w, hh, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, h)
            reader.setOnImageAvailableListener({ r -> frame(r, w, hh) }, h)
        } catch (e: Exception) { stopSelf() }
        return START_NOT_STICKY
    }
    private fun frame(r: ImageReader, w: Int, h: Int) {
        val img = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return
        try {
            val now = System.currentTimeMillis()
            if (now - lastSent < 45) return          // about 20 frames per second
            lastSent = now
            val pl = img.planes[0]; val buf = pl.buffer; val rs = pl.rowStride; val ps = pl.pixelStride
            // landscape screen: fit the whole picture (black bars); portrait screen: centre band of the screen, full width
            var dw: Int; var dh: Int; var ox: Int; var oy: Int; var sx0 = 0; var sy0 = 0; var sw = w; var sh = h
            if (w.toFloat() / h >= 2f) { dh = 64; dw = (64f * w / h).toInt().coerceAtMost(128); ox = (128 - dw) / 2; oy = 0 }
            else if (w.toFloat() / h >= 1.2f) { dw = 128; dh = (128f * h / w).toInt().coerceAtMost(64); ox = 0; oy = (64 - dh) / 2 }
            else { dw = 128; dh = 64; ox = 0; oy = 0; sh = w / 2; sy0 = ((h - sh) * 0.42f).toInt() }   // portrait: 2:1 band, a bit above the centre
            val out = ByteArray(1024)
            for (y in 0 until dh) {
                val sy = sy0 + y * sh / dh
                for (x in 0 until dw) {
                    val sx = sx0 + x * sw / dw
                    val o = sy * rs + sx * ps
                    val rr = buf.get(o).toInt() and 255; val gg = buf.get(o + 1).toInt() and 255; val bb = buf.get(o + 2).toInt() and 255
                    var lum = (rr * 77 + gg * 150 + bb * 29) shr 8                    // 0..255
                    lum = ((lum - 24) * 285 shr 8).coerceIn(0, 255)                       // a little contrast
                    val px = ox + x; val py = oy + y
                    if (lum * 17 / 256 > bayer[(py and 3) * 4 + (px and 3)]) out[px + (py shr 3) * 128] = (out[px + (py shr 3) * 128].toInt() or (1 shl (py and 7))).toByte()
                }
            }
            sock?.send(DatagramPacket(out, 1024, addr, 4210))
        } catch (_: Exception) {
        } finally { img.close() }
    }
    override fun onDestroy() {
        try { vd?.release() } catch (_: Exception) {}
        try { ir?.close() } catch (_: Exception) {}
        try { proj?.stop() } catch (_: Exception) {}
        try { sock?.close() } catch (_: Exception) {}
        try { th?.quitSafely() } catch (_: Exception) {}
        super.onDestroy()
    }
}
