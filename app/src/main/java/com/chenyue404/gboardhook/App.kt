package com.chenyue404.gboardhook

import android.app.Application
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.CopyOnWriteArraySet

class App : Application(), XposedServiceHelper.OnServiceListener {

    companion object {
        @Volatile
        var xposedService: XposedService? = null
            private set

        private val serviceStateListeners = CopyOnWriteArraySet<ServiceStateListener>()

        fun addServiceStateListener(
            listener: ServiceStateListener,
            notifyImmediately: Boolean = true
        ) {
            serviceStateListeners.add(listener)
            if (notifyImmediately) {
                listener.onServiceStateChanged(xposedService)
            }
        }

        fun removeServiceStateListener(listener: ServiceStateListener) {
            serviceStateListeners.remove(listener)
        }
    }

    interface ServiceStateListener {
        fun onServiceStateChanged(service: XposedService?)
    }

    override fun onCreate() {
        super.onCreate()
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        xposedService = service
        for (listener in serviceStateListeners) {
            listener.onServiceStateChanged(service)
        }
    }

    override fun onServiceDied(service: XposedService) {
        if (xposedService === service) {
            xposedService = null
        }
        for (listener in serviceStateListeners) {
            listener.onServiceStateChanged(xposedService)
        }
    }
}
