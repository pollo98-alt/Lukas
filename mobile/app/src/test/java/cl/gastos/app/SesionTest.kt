package cl.gastos.app

import cl.gastos.app.data.Credenciales
import cl.gastos.app.data.Persona
import cl.gastos.app.data.Sesion
import cl.gastos.app.notificaciones.NotificacionListener
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Entrar con Google: lo que decide el teléfono (sin servidor ni cuentas reales). */
class SesionTest {

    @Test
    fun soloSeBorranLosDatosLocalesSiEntraOtraPersona() {
        assertTrue(Sesion.cambioDePersona(2, 3))
        assertFalse(Sesion.cambioDePersona(2, 2))
        assertFalse(Sesion.cambioDePersona(null, 2))   // no se sabe de quién eran: no se borra nada
    }

    @Test
    fun muestraElMotivoDelServidorYNuncaUnaRespuestaRara() {
        assertEquals("Escribe un correo @gmail.com", Sesion.motivo("{\"error\":\"Escribe un correo @gmail.com\"}"))
        for (raro in listOf(null, "", "<html>502</html>", "{}", "[]", "{\"error\":\"\"}")) assertNull(Sesion.motivo(raro))
        assertEquals("No hay conexión a internet", Sesion.explicar(java.net.UnknownHostException("host")))
        assertEquals("La clave del servidor no es correcta", Sesion.explicar(Sesion.Falla("La clave del servidor no es correcta")))
        assertEquals("No se pudo completar. Intenta de nuevo", Sesion.explicar(IllegalStateException("detalle interno")))
    }

    /** Las claves pegadas se revisan antes de preguntarle al servidor: un carácter raro no puede ir en la petición. */
    @Test
    fun soloElRechazoDeLaClaveEsSesionCerrada() {
        fun http(codigo: Int) = retrofit2.HttpException(retrofit2.Response.error<Any>(codigo, "{}".toResponseBody(null)))
        assertTrue(Sesion.cerrada(http(401)))
        // Sin internet, servidor caído o bloqueo por intentos: la sesión sigue siendo buena
        for (otro in listOf(http(429), http(500), http(503), java.net.UnknownHostException())) assertFalse(Sesion.cerrada(otro))
    }

    @Test
    fun siEntraOtraPersonaNoSeTomanLosAvisosQueQuedabanEnLaBarra() {
        val ahora = 1_800_000_000_000L
        val hora = 3_600_000L
        // Nadie más usó Lukas aquí: valen los de hasta 3 días, por si llegaron antes de dar el permiso
        assertEquals(ahora - 72 * hora, NotificacionListener.avisosDesde(ahora, 0))
        // Entró otra persona hace 2 horas: lo anterior era de quien estaba antes
        assertEquals(ahora - 2 * hora, NotificacionListener.avisosDesde(ahora, ahora - 2 * hora))
        // Entró hace una semana: vuelve a valer el límite de 3 días
        assertEquals(ahora - 72 * hora, NotificacionListener.avisosDesde(ahora, ahora - 168 * hora))
    }

    @Test
    fun lasClavesPegadasSeRevisanAntesDeUsarlas() {
        val buena = "clave-inventada-0123456789"
        fun c(api: String = buena, notif: String = buena, chat: String = buena) = Credenciales.validar(Credenciales.Claves(api, notif, chat))
        assertNull(c())
        assertEquals("La clave del servidor debe tener al menos 16 caracteres", c(api = "corta"))
        assertEquals("La clave de notificaciones tiene caracteres no válidos", c(notif = "con espacios 0123456789"))
        assertEquals("La clave del asistente tiene caracteres no válidos", c(chat = "eñe-0123456789-0123456789"))
    }

    /** Google avisa con el mismo error si cierras el selector o si la app está mal registrada: el código lo distingue. */
    @Test
    fun elCodigoDeGoogleSeMuestraSoloSiExiste() {
        assertEquals("", cl.gastos.app.ui.EntrarGoogle.codigo("activity is cancelled by the user."))
        assertEquals("", cl.gastos.app.ui.EntrarGoogle.codigo(null))
        assertEquals(" (código 16)", cl.gastos.app.ui.EntrarGoogle.codigo("[16] Account reauth failed."))
        assertEquals(" (código 28444)", cl.gastos.app.ui.EntrarGoogle.codigo("During begin sign in: [28444] Developer console is not set up correctly."))
    }

    @Test
    fun describeLaSituacionDeCadaPersona() {
        fun p(id: Int, correo: String?, vinculada: Boolean, acceso: Boolean) = Persona(id, "maria_jose", correo, vinculada, acceso)
        assertEquals("Maria Jose", p(2, null, false, false).nombreVisible)
        assertEquals("Dueño", p(1, null, false, true).situacion)
        assertEquals("Autorizada, aún no entra", p(2, "m@gmail.com", false, false).situacion)
        assertEquals("Entra con Google", p(2, "m@gmail.com", true, true).situacion)
        assertEquals("Usa claves; agrega su Gmail", p(2, null, false, true).situacion)
        assertEquals("Sin acceso", p(2, null, false, false).situacion)
    }
}
