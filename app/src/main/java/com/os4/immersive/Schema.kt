// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 Lewewe (HyperImmersive, https://github.com/Lewewe/HyperImmersive)
package com.os4.immersive

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import java.util.Locale

/**
 * HyperImmersive's settings page as data, for HMC-E's Extensions page to draw (Bridge's `schema`).
 * The format is HMC-E's, see its ExtensionSchema.kt. Strings come in [localeTag], HMC-E's language.
 */
internal object Schema {
    fun build(context: Context, localeTag: String?): Bundle {
        val c = localeTag?.let { tag ->
            context.createConfigurationContext(Configuration(context.resources.configuration)
                .apply { setLocale(Locale.forLanguageTag(tag)) })
        } ?: context
        fun item(type: String, key: String?, title: Int, summary: Int?, vararg requires: String,
                 extra: Bundle.() -> Unit = {}) = Bundle().apply {
            putString("type", type)
            key?.let { putString("key", it) }
            putString("title", c.getString(title))
            summary?.let { putString("summary", c.getString(it)) }
            if (requires.isNotEmpty()) putStringArray("requires", arrayOf(*requires))
            extra()
        }
        // A group with a tab sits in that tab (HMC-E groups them by label); older HMC-E ignores it.
        fun group(title: Int?, vararg items: Bundle, tab: Int? = null) = Bundle().apply {
            title?.let { putString("title", c.getString(it)) }
            tab?.let { putString("tab", c.getString(it)) }
            putParcelableArrayList("items", arrayListOf(*items))
        }
        fun time(key: String, title: Int, summary: Int, max: Int) =
            item("time", key, title, summary, "enabled") {
                putInt("min", 10)
                putInt("max", max)
                putString("warning", c.getString(R.string.schema_never_warning))
            }
        val groups = arrayListOf(
            group(null,
                item("switch", "enabled", R.string.schema_standby, R.string.schema_standby_summary),
                item("action", null, R.string.schema_preview, R.string.schema_preview_summary) {
                    putString("method", "preview")
                }),
            group(null, tab = R.string.schema_group_appearance,
                items = arrayOf(item("switch", "blurBackdrop", R.string.schema_blur, R.string.schema_blur_summary, "enabled"))),
            group(null, tab = R.string.schema_group_appearance, items = arrayOf(
                item("switch", "gradientBackground", R.string.schema_gradient, R.string.schema_gradient_summary, "enabled", "blurBackdrop"),
                item("choice", "gradientStyle", R.string.schema_gradient_style, null, "enabled", "blurBackdrop", "gradientBackground") {
                    putStringArrayList("choices", arrayListOf(c.getString(R.string.schema_gradient_regions),
                        c.getString(R.string.schema_gradient_mesh)))
                })),
            // Xiaomi Immersive Lyrics first, on its own.
            group(null, tab = R.string.schema_group_lyrics,
                items = arrayOf(item("switch", "xil", R.string.schema_xil, R.string.schema_xil_summary, "enabled"))),
            group(null, tab = R.string.schema_group_lyrics,
                items = arrayOf(item("switch", "hdr", R.string.schema_hdr, R.string.schema_hdr_summary, "enabled"))),
            group(null, tab = R.string.schema_group_lyrics, items = arrayOf(
                item("switch", "lyricsBeside", R.string.schema_lyrics_beside, R.string.schema_lyrics_beside_summary, "enabled"),
                // Which way the lyric opens beside the cover; greyed out until that switch is on.
                item("choice", "lyricsStyle", R.string.schema_lyrics_style, null, "enabled", "lyricsBeside") {
                    putStringArrayList("choices", arrayListOf(c.getString(R.string.schema_lyrics_style_thumb),
                        c.getString(R.string.schema_lyrics_style_column)))
                })),
            group(null, tab = R.string.schema_group_timing, items = arrayOf(
                time("idleSeconds", R.string.schema_idle, R.string.schema_idle_summary, 3600),
                time("offSeconds", R.string.schema_off, R.string.schema_off_summary, 86_400))),
        )
        return Bundle().apply { putParcelableArrayList("groups", groups) }
    }
}
