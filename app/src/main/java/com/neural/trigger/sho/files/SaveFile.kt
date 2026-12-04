package com.neural.trigger.sho.files

import android.content.Context
import android.content.Intent
import android.net.Uri

object SaveFile {
    fun intent(name:String,mime:String="text/plain")=Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE); type=mime; putExtra(Intent.EXTRA_TITLE,name)
    }
    fun write(context:Context,uri:Uri,data:ByteArray) {
        context.contentResolver.openOutputStream(uri,"w")?.use{it.write(data)} ?: error("Could not write selected file")
    }
}
