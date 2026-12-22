// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 Lewewe (HyperImmersive, https://github.com/Lewewe/HyperImmersive)
package com.os4.immersive

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.provider.Settings
import android.util.Log

/**
 * HyperImmersive has no screen of its own: it is an extension of HyperMusicCover-Enhanced, whose
 * Extensions page reads and sets it through [call] (as it does HyperCanvas). Only HMC-E, signed
 * like this app, is answered.
 * - `query`: its state, see [state]; also starts the watcher if it should be running. Its
 *   `stage` ("Alpha", "Beta", or none for a stable release) is the pill HMC-E shows by the name.
 * - `configure`: any of `enabled` (the watcher), `blurBackdrop`, `gradientBackground`, `gradientStyle`, `xil`, `hdr`, `idleSeconds`, `offSeconds`; returns the state.
 * - `preview`: StandBy now, whatever the phone is doing.
 * - `schema`: the settings page HMC-E draws, see [Schema]; `locale` in the extras picks its language.
 */
class Bridge : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val c = context ?: return null
        val uid = Binder.getCallingUid()
        if (method == "wake" && uid == 0) return Bundle()
        // HyperOS can hide a signed host from package lookups during cross-app IPC.
        if (!(uid >= android.os.Process.FIRST_APPLICATION_UID &&
                c.checkCallingPermission(MANAGE_EXTENSION) == PackageManager.PERMISSION_GRANTED)) {
            val caller = c.packageManager.getPackagesForUid(uid)?.firstOrNull { it in HOSTS } ?: return null
            if (c.packageManager.checkSignatures(caller, c.packageName) != PackageManager.SIGNATURE_MATCH) return null
        }
        Prefs.rememberHostUid(c, uid)
        when (method) {
            "configure" -> extras?.let { e ->
                if (e.containsKey("blurBackdrop")) Prefs.setBlurBackdrop(c, e.getBoolean("blurBackdrop"))
                if (e.containsKey("lyricsBeside")) Prefs.setLyricsBeside(c, e.getBoolean("lyricsBeside"))
                if (e.containsKey("lyricsStyle")) Prefs.setLyricsStyle(c, e.getInt("lyricsStyle"))
                if (e.containsKey("gradientBackground")) Prefs.setGradient(c, e.getBoolean("gradientBackground"))
                if (e.containsKey("gradientStyle")) Prefs.setGradientStyle(c, e.getInt("gradientStyle"))
                if (e.containsKey("xil")) Prefs.setXil(c, e.getBoolean("xil"))
                if (e.containsKey("hdr")) Prefs.setHdr(c, e.getBoolean("hdr"))
                if (e.containsKey("idleSeconds")) Prefs.setIdleSeconds(c, e.getInt("idleSeconds"))
                if (e.containsKey("offSeconds")) Prefs.setOffSeconds(c, e.getInt("offSeconds"))
                if (e.containsKey("enabled")) {
                    Prefs.setEnabled(c, e.getBoolean("enabled"))
                    watch(c)
                }
            }
            "preview" -> preview(c)
            "schema" -> return Schema.build(c, extras?.getString("locale"))
            "requestScopes" -> ScopeRequester.requestScope()
            // After an install nothing has started the watcher yet, and the boot receiver may not fire.
            "query" -> if (!StandbyService.running) watch(c)
            else -> return null
        }
        return state(c)
    }

    /** Whether SystemUI has [Hooks] loaded; null when it did not answer in time. */
    private fun hookActive(c: Context): Boolean? {
        val done = java.util.concurrent.CountDownLatch(1)
        var active = false
        val installTime = c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime
        c.sendOrderedBroadcast(Intent(EdgeLock.ACTION).setPackage(EdgeLock.SYSTEMUI)
            .putExtra(EdgeLock.PING, true).addFlags(Intent.FLAG_RECEIVER_FOREGROUND), null,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    active = resultCode == EdgeLock.LOADED && installTime > 0 &&
                        getResultExtras(false)?.getLong(EdgeLock.INSTALL_TIME) == installTime
                    done.countDown()
                }
            }, android.os.Handler(android.os.Looper.getMainLooper()), 0, null, null)
        return if (done.await(HOOK_ANSWER_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) active else null
    }

    private fun state(c: Context) = Bundle().apply {
        putBoolean("installed", true)
        putInt("setupProtocol", 1)
        val scopeState = ScopeRequester.state()
        putString("scopeState", scopeState)
        putBoolean("scopesGranted", scopeState == "ready")
        hookActive(c)?.let { putBoolean("hookActive", it) }
        val version = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull()
        putString("version", version)
        stage(version)?.let { putString("stage", it) }
        putBoolean("enabled", Prefs.enabled(c))
        putBoolean("watching", StandbyService.running)
        putBoolean("blurBackdrop", Prefs.blurBackdrop(c))
        putBoolean("lyricsBeside", Prefs.lyricsBeside(c))
        putInt("lyricsStyle", Prefs.lyricsStyle(c))
        putBoolean("gradientBackground", Prefs.gradient(c))
        putInt("gradientStyle", Prefs.gradientStyle(c))
        putBoolean("xil", Prefs.xil(c))
        putBoolean("hdr", Prefs.hdr(c))
        putInt("idleSeconds", Prefs.idleSeconds(c))
        putInt("offSeconds", Prefs.offSeconds(c))
        putBoolean("notificationAccess", c.getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(c, MediaListener::class.java)))
        putBoolean("backgroundStart", Settings.canDrawOverlays(c))
        putBoolean("notifications", c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED)
        putBoolean("lockScreen", c.getSystemService(NotificationManager::class.java).canUseFullScreenIntent())
        putBoolean("calendar", c.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED)
    }

    /** Android 15 only lets an app start activities from the background while an overlay of its is visible. */
    private fun preview(c: Context) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        main.post {
            val wm = c.getSystemService(android.view.WindowManager::class.java)
            val anchor = android.view.View(c)
            runCatching {
                wm.addView(anchor, android.view.WindowManager.LayoutParams(1, 1,
                    android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    android.graphics.PixelFormat.TRANSLUCENT))
            }
            main.postDelayed({
                runCatching { c.startActivity(Intent(c, StandbyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }, PREVIEW_ANCHOR_MS)
            main.postDelayed({ runCatching { wm.removeView(anchor) } }, PREVIEW_ANCHOR_MS * 5)
        }
    }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    companion object {
        /** The release stage in the version name's suffix: "0.4.0-beta" is "Beta". */
        internal fun stage(version: String?): String? = version?.substringAfter('-', "")
            ?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }

        private val HOSTS = setOf("com.yzc26623.HyperMusicCoverEnhanced", "top.yzc26623.HMCEnhanced")
        private const val MANAGE_EXTENSION = "com.yzc26623.HyperImmersive.permission.MANAGE_EXTENSION"
        private const val PREVIEW_ANCHOR_MS = 200L
        private const val HOOK_ANSWER_MS = 1_500L

        /** HI is an extension: without HMC-E, signed like this app, it does not run. */
        fun hmcReady(c: Context): Boolean {
            val identity = Binder.clearCallingIdentity()
            try {
                val uid = Prefs.hostUid(c)
                if (uid >= android.os.Process.FIRST_APPLICATION_UID &&
                    c.checkPermission(MANAGE_EXTENSION, -1, uid) == PackageManager.PERMISSION_GRANTED) return true
                return HOSTS.any { c.packageManager.checkSignatures(it, c.packageName) == PackageManager.SIGNATURE_MATCH }
            } catch (e: RuntimeException) {
                Log.w("HyperImmersive", "HMC-E signature check failed", e)
                return false
            } finally {
                Binder.restoreCallingIdentity(identity)
            }
        }

        /** The watcher as [Prefs.enabled] wants it, while HMC-E is there. */
        fun watch(c: Context) {
            val i = Intent(c, StandbyService::class.java)
            if (!Prefs.enabled(c)) {
                c.stopService(i)
            } else if (hmcReady(c)) {
                runCatching { c.startForegroundService(i) }
                    .onFailure { Log.w("HyperImmersive", "StandBy watcher could not start", it) }
            } else {
                Log.w("HyperImmersive", "StandBy watcher could not verify HMC-E")
                c.stopService(i)
            }
        }
    }
}

/** With no screen to start it from, the watcher comes back by itself after a reboot or an update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Bridge.watch(c)
        }
    }
}
