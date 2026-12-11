package app.orchard.tv.lite

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bridge to Anker Nebula D2421's SDMC Microcast service and widget provider.
 *
 * The V56 optical engine MCU reports battery percentage over UART rather than through
 * Android's BatteryManager, and HDMI input switching is exposed via MicrocastService
 * rather than TvInputManager.
 */
object SdmcMicrocast {

    const val WIDGET_AUTHORITY = "tvlauncher.widget"
    val WIDGET_URI: Uri by lazy { Uri.parse("content://$WIDGET_AUTHORITY/widget") }
    const val ACTION_CHARGER_CHANGED = "com.sdmc.microcast.chargerchanged"
    const val EXTRA_CHARGE_STATUS = "charge_status"

    private const val SERVICE_PKG = "com.sdmc.microcast.microcastservice"
    private const val SERVICE_CLS = "com.sdmc.microcast.server.MicrocastService"
    private const val INTERFACE_MANAGER = "com.sdmc.microcast.aidl.IMicrocastManager"
    private const val INTERFACE_CALLBACK = "com.sdmc.microcast.aidl.ICallback"

    private const val CMD_SWITCH_HDMI = 0x500f
    private const val CMD_BATTERY_CAPACITY = 0x501c
    private const val REQUEST_TIMEOUT_MS = 4000L

    data class WidgetState(val percent: Int, val charging: Boolean)

    private data class PendingRequest(
        val cmd: Int,
        val onSuccess: (String) -> Unit,
        val onFailure: (String) -> Unit,
        val timeoutTask: Runnable
    )

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val io by lazy { Executors.newSingleThreadExecutor() }
    private val lock = Any()

    private var appContext: Context? = null
    private var bound = false
    private var binding = false
    private var remote: IBinder? = null
    private val pending = ArrayList<PendingRequest>()

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val drained: List<PendingRequest>
            synchronized(lock) {
                binding = false
                remote = service
                drained = ArrayList(pending)
                pending.clear()
            }
            for (req in drained) {
                main.removeCallbacks(req.timeoutTask)
                if (service != null) {
                    dispatchTransact(service, req.cmd, req.onSuccess, req.onFailure)
                } else {
                    main.post { req.onFailure("null binder") }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            synchronized(lock) {
                remote = null
            }
        }
    }

    fun hasWidgetProvider(context: Context): Boolean =
        context.packageManager.resolveContentProvider(WIDGET_AUTHORITY, 0) != null

    fun serviceIntent(): Intent = Intent().setClassName(SERVICE_PKG, SERVICE_CLS)

    fun hasService(context: Context): Boolean {
        val info = context.packageManager.resolveService(serviceIntent(), 0) ?: return false
        return info.serviceInfo?.exported == true
    }

    internal fun isD2421Model(model: String?, device: String?, product: String?): Boolean {
        val m = model.orEmpty()
        val d = device.orEmpty()
        val p = product.orEmpty()
        return m.equals("D2421", ignoreCase = true) ||
            m.contains("D2421", ignoreCase = true) ||
            (d.equals("DM8261", ignoreCase = true) && p.contains("NEBULA", ignoreCase = true))
    }

    fun isD2421(context: Context): Boolean =
        isD2421Model(android.os.Build.MODEL, android.os.Build.DEVICE, android.os.Build.PRODUCT) ||
            hasWidgetProvider(context) ||
            hasService(context)

    internal fun versionLabel(version: String, d2421: Boolean): String =
        if (d2421) "$version · Lite (Nebula Capsule II / D2421)" else "$version · Lite"

    fun parseWidgetTitle(title: String?): WidgetState? {
        val trimmed = title?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        if (trimmed.equals("charging", ignoreCase = true)) {
            return WidgetState(percent = -1, charging = true)
        }
        val pct = trimmed.toIntOrNull() ?: return null
        return if (pct in 0..100) WidgetState(percent = pct, charging = false) else null
    }

    fun parseCapacityResponse(result: String?): Int? {
        val pct = result?.trim()?.toIntOrNull() ?: return null
        return if (pct in 0..100) pct else null
    }

    fun queryWidget(context: Context): WidgetState? {
        val cursor = try {
            context.contentResolver.query(WIDGET_URI, arrayOf("icon", "title", "action"), null, null, null)
        } catch (_: Throwable) {
            null
        } ?: return null
        try {
            if (!cursor.moveToFirst()) return null
            val idx = cursor.getColumnIndex("title")
            if (idx < 0) return null
            return parseWidgetTitle(cursor.getString(idx))
        } catch (_: Throwable) {
            return null
        } finally {
            cursor.close()
        }
    }

    fun bind(context: Context) {
        if (!hasService(context)) return
        val ctx = context.applicationContext
        synchronized(lock) {
            if (bound || binding) return
            appContext = ctx
            binding = true
        }
        val ok = try {
            ctx.bindService(serviceIntent(), conn, Context.BIND_AUTO_CREATE)
        } catch (_: Throwable) {
            false
        }
        synchronized(lock) {
            if (ok) {
                bound = true
            } else {
                binding = false
            }
        }
    }

    fun unbind(context: Context) {
        val ctx: Context
        val wasBound: Boolean
        val drained: List<PendingRequest>
        synchronized(lock) {
            wasBound = bound
            bound = false
            binding = false
            remote = null
            ctx = appContext ?: context.applicationContext
            drained = ArrayList(pending)
            pending.clear()
        }
        for (req in drained) {
            main.removeCallbacks(req.timeoutTask)
        }
        if (wasBound) {
            try {
                ctx.unbindService(conn)
            } catch (_: Throwable) {
            }
        }
    }

    fun switchToHdmi(context: Context, onFailure: () -> Unit) {
        request(context, CMD_SWITCH_HDMI, onSuccess = {}, onFailure = { onFailure() })
    }

    fun queryBatteryCapacity(context: Context, onResult: (Int?) -> Unit) {
        request(
            context,
            CMD_BATTERY_CAPACITY,
            onSuccess = { onResult(parseCapacityResponse(it)) },
            onFailure = { onResult(null) }
        )
    }

    private fun request(
        context: Context,
        cmd: Int,
        onSuccess: (String) -> Unit,
        onFailure: (String) -> Unit
    ) {
        if (!hasService(context)) {
            main.post { onFailure("service unavailable") }
            return
        }
        val activeRemote: IBinder?
        var reqToTimeout: PendingRequest? = null
        synchronized(lock) {
            val r = remote
            if (r != null && r.isBinderAlive) {
                activeRemote = r
            } else {
                activeRemote = null
                remote = null
                lateinit var req: PendingRequest
                val timeoutTask = Runnable {
                    val removed = synchronized(lock) { pending.remove(req) }
                    if (removed) onFailure("timeout")
                }
                req = PendingRequest(cmd, onSuccess, onFailure, timeoutTask)
                reqToTimeout = req
                pending.add(req)
            }
        }
        if (activeRemote != null) {
            dispatchTransact(activeRemote, cmd, onSuccess, onFailure)
        } else {
            reqToTimeout?.let { main.postDelayed(it.timeoutTask, REQUEST_TIMEOUT_MS) }
            bind(context)
        }
    }

    private fun dispatchTransact(
        service: IBinder,
        cmd: Int,
        onSuccess: (String) -> Unit,
        onFailure: (String) -> Unit
    ) {
        io.execute {
            val cb = CallbackBinder(onSuccess, onFailure)
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(INTERFACE_MANAGER)
                data.writeStrongBinder(cb)
                data.writeInt(cmd)
                data.writeIntArray(null)
                val ok = service.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0)
                if (!ok) {
                    cb.deliverFailure("transact failed")
                } else {
                    reply.readException()
                }
            } catch (t: Throwable) {
                cb.deliverFailure(t.message ?: "transact error")
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
    }

    private class CallbackBinder(
        private val onSuccess: (String) -> Unit,
        private val onFailure: (String) -> Unit
    ) : Binder() {

        private val done = AtomicBoolean(false)

        fun deliverSuccess(result: String) {
            if (done.compareAndSet(false, true)) {
                main.post { onSuccess(result) }
            }
        }

        fun deliverFailure(error: String) {
            if (done.compareAndSet(false, true)) {
                main.post { onFailure(error) }
            }
        }

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            return when (code) {
                1 -> {
                    data.enforceInterface(INTERFACE_CALLBACK)
                    val res = data.readString().orEmpty()
                    reply?.writeNoException()
                    deliverSuccess(res)
                    true
                }
                2 -> {
                    data.enforceInterface(INTERFACE_CALLBACK)
                    val err = data.readString().orEmpty()
                    reply?.writeNoException()
                    deliverFailure(err)
                    true
                }
                IBinder.INTERFACE_TRANSACTION -> {
                    reply?.writeString(INTERFACE_CALLBACK)
                    true
                }
                else -> super.onTransact(code, data, reply, flags)
            }
        }
    }
}
