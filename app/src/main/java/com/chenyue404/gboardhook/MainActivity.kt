package com.chenyue404.gboardhook

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.net.toUri
import io.github.libxposed.service.XposedService

/**
 * Created by cy on 2022/1/14.
 */
class MainActivity : Activity(), App.ServiceStateListener {

    private lateinit var sw0: Switch
    private lateinit var et0: EditText
    private lateinit var et1: EditText
    private lateinit var bt0: Button
    private lateinit var swLog: Switch

    private var remotePrefs: SharedPreferences? = null
    private var prefsLoaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        sw0 = findViewById(R.id.sw0)
        et0 = findViewById(R.id.et0)
        et1 = findViewById(R.id.et1)
        bt0 = findViewById(R.id.bt0)
        swLog = findViewById(R.id.swLog)

        bt0.setOnClickListener {
            val pref = remotePrefs
            if (pref == null) {
                Toast.makeText(this, R.string.service_not_connected, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val num = et0.text.toString().toIntOrNull() ?: PluginEntry.DEFAULT_NUM
            val time = et1.text.toString().toLongOrNull() ?: PluginEntry.DEFAULT_TIME
            val switchOn = sw0.isChecked.toString()
            pref.edit().apply {
                putString(PluginEntry.SP_KEY, "$num,$time,$switchOn")
                putBoolean(PluginEntry.SP_KEY_LOG, swLog.isChecked)
                apply()
            }

            startActivity(
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    addCategory(Intent.CATEGORY_DEFAULT)
                    data = "package:${PluginEntry.PACKAGE_NAME}".toUri()
                }
            )
        }

        findViewById<TextView>(R.id.tvHint).setOnClickListener {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    "https://github.com/chenyue404/GboardHook".toUri()
                )
            )
        }
    }

    override fun onStart() {
        super.onStart()
        App.addServiceStateListener(this, notifyImmediately = true)
    }

    override fun onStop() {
        App.removeServiceStateListener(this)
        super.onStop()
    }

    override fun onServiceStateChanged(service: XposedService?) {
        runOnUiThread {
            if (service == null) {
                remotePrefs = null
                bt0.isEnabled = false
                return@runOnUiThread
            }
            bt0.isEnabled = true
            val pref = try {
                service.getRemotePreferences(PluginEntry.SP_FILE_NAME)
            } catch (e: Throwable) {
                Log.e("MainActivity", "getRemotePreferences failed", e)
                Toast.makeText(this, R.string.service_not_connected, Toast.LENGTH_SHORT).show()
                null
            }
            remotePrefs = pref
            if (pref != null && !prefsLoaded) {
                prefsLoaded = true
                pref.getString(PluginEntry.SP_KEY, null)?.split(",")?.let { list ->
                    if (list.isNotEmpty()) et0.setText(list[0])
                    if (list.size > 1) et1.setText(list[1])
                    val switchOn = list.getOrNull(2)?.equals("true", true) ?: false
                    sw0.isChecked = switchOn
                }
                swLog.isChecked = pref.getBoolean(PluginEntry.SP_KEY_LOG, false)
            }
        }
    }
}
