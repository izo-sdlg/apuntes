package com.conexion.apuntes.documento

import android.content.Context

/** Adaptador Android para inicializar [JournalAutoguardado] dentro de `context.filesDir`. */
fun JournalAutoguardado.Companion.desdeContexto(context: Context): JournalAutoguardado =
    desdeFilesDir(context.filesDir)
