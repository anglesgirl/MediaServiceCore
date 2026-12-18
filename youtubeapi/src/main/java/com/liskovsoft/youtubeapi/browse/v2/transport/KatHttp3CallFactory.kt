package com.liskovsoft.youtubeapi.browse.v2.transport

import com.liskovsoft.sharedutils.http3.KatHttp3Diagnostics
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Timeout
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** A cancellation handle shared by the OkHttp call and its strict H3 operation. */
internal class KatHttp3CallControl {
    private val cancelled = AtomicBoolean(false)
    @Volatile private var cancelAction: (() -> Unit)? = null

    fun attach(action: () -> Unit) {
        synchronized(this) {
            if (cancelled.get()) {
                action()
            } else {
                cancelAction = action
            }
        }
    }

    fun cancel() {
        val action = synchronized(this) {
            if (!cancelled.compareAndSet(false, true)) return
            cancelAction.also { cancelAction = null }
        }
        action?.invoke()
    }
}

internal object KatHttp3CallRegistry {
    private val controls = ConcurrentHashMap<Call, KatHttp3CallControl>()

    fun register(call: Call): KatHttp3CallControl = KatHttp3CallControl().also { controls[call] = it }
    fun controlFor(call: Call): KatHttp3CallControl? = controls[call]
    fun remove(call: Call) { controls.remove(call) }
    fun cancel(call: Call) { controls[call]?.cancel() }
}

/** Delegates normal requests unchanged and forwards cancellation to the H3 request when routed. */
internal class KatHttp3CallFactory(private val client: OkHttpClient) : Call.Factory {
    override fun newCall(request: Request): Call {
        val delegate = client.newCall(request)
        KatHttp3CallRegistry.register(delegate)
        return ControlCall(delegate, this)
    }

    private class ControlCall(
        private val delegate: Call,
        private val factory: KatHttp3CallFactory,
    ) : Call {
        override fun request(): Request = delegate.request()

        @Throws(IOException::class)
        override fun execute(): Response = try {
            recordBrowseCallFactoryEntry(delegate.request())
            delegate.execute()
        } finally {
            KatHttp3CallRegistry.remove(delegate)
        }

        override fun enqueue(responseCallback: Callback) {
            recordBrowseCallFactoryEntry(delegate.request())
            delegate.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    KatHttp3CallRegistry.remove(delegate)
                    responseCallback.onFailure(this@ControlCall, e)
                }

                @Throws(IOException::class)
                override fun onResponse(call: Call, response: Response) {
                    KatHttp3CallRegistry.remove(delegate)
                    responseCallback.onResponse(this@ControlCall, response)
                }
            })
        }

        override fun cancel() {
            KatHttp3CallRegistry.cancel(delegate)
            delegate.cancel()
            KatHttp3CallRegistry.remove(delegate)
        }

        override fun isExecuted(): Boolean = delegate.isExecuted()
        override fun isCanceled(): Boolean = delegate.isCanceled()
        override fun timeout(): Timeout = delegate.timeout()
        override fun clone(): Call = factory.newCall(delegate.request())
    }
}

private fun recordBrowseCallFactoryEntry(request: Request) {
    if (request.method() == "POST" && request.url().encodedPath() == "/youtubei/v1/browse") {
        KatHttp3Diagnostics.recordCallFactoryEntry(request.url().host())
    }
}
