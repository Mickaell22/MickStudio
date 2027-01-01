package com.mickaell.mickstudio

import android.app.Application

/** Se puede empezar desde la app, la burbuja o un acceso directo: lo guardado se abre antes que todo. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Registro.abrir(this)
        Taller.abrir(this)
        Cuentas.abrir(this)
        Accesos.abrir(this)
        Sonido.abrir(this)
        Chat.abrir(this)
        Flotante.abrir(this)
    }
}
