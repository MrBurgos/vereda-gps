package com.vereda.gps

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

object Share {
    /** Abre el menú de compartir de Android para guardar o enviar el archivo. */
    fun file(ctx: Context, f: ExportFile) {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, f.name)
        file.writeBytes(f.bytes)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = f.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Guardar o compartir").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
