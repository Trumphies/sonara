package com.sonara.app.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

fun showToast(context: Context, message: String, long: Boolean = false) {
    val appContext = context.applicationContext
    val duration = if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
    if (Looper.myLooper() == Looper.getMainLooper()) {
        Toast.makeText(appContext, message, duration).show()
    } else {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(appContext, message, duration).show()
        }
    }
}
