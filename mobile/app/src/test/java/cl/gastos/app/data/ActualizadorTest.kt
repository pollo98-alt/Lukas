package cl.gastos.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActualizadorTest {
    private val sha = "a".repeat(64)
    private fun v(code: Int = 30, url: String = "https://tuproyectosupabase.supabase.co/storage/v1/object/public/app/Lukas-0.9.13.apk",
                  sha256: String = sha) = VersionApp(code, "0.9.13", url, sha256, null)

    @Test
    fun soloOfreceVersionesNuevasDelBucketDeLaApp() {
        assertTrue(Actualizador.esValida(v(), instalada = 25))
        assertFalse(Actualizador.esValida(v(code = 25), instalada = 25))      // misma versión
        assertFalse(Actualizador.esValida(v(code = 20), instalada = 25))      // más antigua
        assertFalse(Actualizador.esValida(null, instalada = 25))
    }

    @Test
    fun rechazaOtrasUrlsYHuellasInvalidas() {
        for (url in listOf("http://tuproyectosupabase.supabase.co/storage/v1/object/public/app/Lukas.apk",
                "https://evil.com/storage/v1/object/public/app/Lukas.apk",
                "https://x.supabase.co.evil.com/storage/v1/object/public/app/Lukas.apk",
                "https://x.supabase.co/storage/v1/object/public/otro/Lukas.apk",
                "https://x.supabase.co/storage/v1/object/public/app/../Lukas.apk")) {
            assertFalse(url, Actualizador.esValida(v(url = url), instalada = 25))
        }
        assertFalse(Actualizador.esValida(v(sha256 = "xyz"), instalada = 25))
        assertFalse(Actualizador.esValida(v(sha256 = "A".repeat(64)), instalada = 25))
    }
}

class AprendizajeTest {
    @Test
    fun avisoDeLoAprendido() {
        org.junit.Assert.assertEquals("Aprendido: las compras de Jet irán en Transporte (corregí 3 compras anteriores)",
            mensajeAprendizaje("Jet", CategoriaCambiada("Transporte", 3)))
        org.junit.Assert.assertEquals("Aprendido: las compras de Jet irán en Transporte",
            mensajeAprendizaje("Jet", CategoriaCambiada("Transporte", 0)))
        org.junit.Assert.assertEquals("Listo. Si cambias otra compra de Jet a la misma categoría, Lukas lo aprende",
            mensajeAprendizaje("Jet", CategoriaCambiada()))
        org.junit.Assert.assertTrue(mensajeAprendizaje(null, null).contains("este comercio"))
    }
}
