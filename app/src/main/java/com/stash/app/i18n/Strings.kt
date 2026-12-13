package com.stash.app.i18n

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import java.util.Locale

/** Resolve at use time, including background notifications on Android 8–12. */
object Strings {
    private lateinit var app: Context
    fun install(context: Context) { app = context.applicationContext }
    fun context(): Context = ContextCompat.getContextForLanguage(app)
    fun locale(): Locale = context().resources.configuration.locales[0]
}
fun tr(@StringRes id: Int, vararg args: Any): String = Strings.context().getString(id, *args)
