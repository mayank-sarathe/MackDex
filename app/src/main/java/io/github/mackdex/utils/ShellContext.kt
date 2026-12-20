package io.github.mackdex.utils

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Resources
import android.view.LayoutInflater

/**
 * The context MackDex's bars, menus and panels are built with. Many of them are created once and keep this context for
 * as long as the service lives, so when the display changes (a TV is plugged in, or the person picks another interface
 * size) the density behind it has to change under them: [swap] points it at a context with the new density, and
 * everything made from it from then on, and every dp looked up through it, follows.
 */
class ShellContext(initial: Context) : ContextWrapper(initial) {
    @Volatile private var current: Context = initial

    fun swap(next: Context) { current = next }

    override fun getResources(): Resources = current.resources
    override fun getAssets(): AssetManager = current.assets
    override fun getTheme(): Resources.Theme = current.theme

    override fun getSystemService(name: String): Any? =
        if (name == Context.LAYOUT_INFLATER_SERVICE) LayoutInflater.from(current).cloneInContext(this)
        else super.getSystemService(name)
}
