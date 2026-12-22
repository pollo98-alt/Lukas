package cl.gastos.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NombreComercioTest {

    private static String n(String comercio) {
        return NombreComercio.mostrar(comercio, "gasto", "Otros");
    }

    @Test
    void quitaIntermediariosCiudadPaisYSociedad() {
        assertEquals("Uber", n("PAYU UBER TRIP SANTIAGO CHL"));
        assertEquals("Soto y Fuentes", n("SOTO Y FUENTES LIMIT SANTIAGO CHL"));
        assertEquals("Sushiejemplo", n("MERPAGO SUSHIEJEMPLO"));
        assertEquals("Pagoya", n("MERPAGO PAGOYA"));
        assertEquals("CCU", n("CCU SANTIAGO CHL"));
        assertEquals("Suc General del Parque", n("SUC GENERAL DEL PARQUE SANTIAGO CHL"));
        assertEquals("Paradiso", n("PARADISO"));
    }

    @Test
    void reconoceMarcas() {
        assertEquals("Smart Fit", n("SMART FIT GIMNASIOS SANTIAGO CHL"));
        assertEquals("Líder", n("HIP LIDER PROVIDENCIA SANTIAGO CHL"));
        assertEquals("Tottus", n("TOTTUS NUNOA NUNOA CHL"));
        assertEquals("Google Play", n("GOOGLE PLAY YOUTUBE GO LAS CONDES CHL"));
        assertEquals("Google Play", n("DL GOOGLE YOUTUBE SANTIAGO CHL"));
        assertEquals("JET", n("PAYU JET SHR SANTIAGO CHL"));
        assertEquals("Anthropic", n("ANTHROPIC SAN FRANCISCO USA"));
        assertEquals("Servipag", n("PAGO SERVIPAG"));
        assertEquals("Uber Eats", n("UBER EATS"));
        assertEquals("PedidosYa", n("PEDIDOSYA *7"));
    }

    @Test
    void personasSoloEnFormatoNombre() {
        assertEquals("Carlos Andres Fuentes", NombreComercio.mostrar("CARLOS ANDRES FUENTES", "ingreso", "Ingresos"));
        assertEquals("Nicolas Bona", NombreComercio.mostrar("Nicolas Bona", "gasto", "Transferencias"));
        assertEquals("Transferencia Recibida", NombreComercio.mostrar("Transferencia recibida", "ingreso", "Ingresos"));
    }

    @Test
    void textosRarosNoRompen() {
        assertEquals("Sin nombre", n(null));
        assertEquals("Sin nombre", n("   "));
        assertEquals("Santiago", n("SANTIAGO"));
    }
}
