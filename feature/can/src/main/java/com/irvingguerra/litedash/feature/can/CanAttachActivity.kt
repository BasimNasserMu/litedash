package com.irvingguerra.litedash.feature.can

import android.app.Activity
import android.os.Bundle

/**
 * Sin pantalla: existe solo para que Android ofrezca "usar siempre LiteDash" al conectar el adaptador CAN
 * (filtro `@xml/can_usb_devices`). Con eso el permiso queda dado. No abre nada: [CanRepository] ya escucha
 * la conexión por su cuenta y se conecta solo.
 */
class CanAttachActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
