package cl.gastos.config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BaseDeDatosUrlTest {

    private static final String ESPERADA =
            "jdbc:postgresql://aws-0-us-east-2.pooler.supabase.com:5432/postgres?sslmode=require";

    @Test
    void jdbcCorrectaSeUsaTalCual() {
        assertEquals(ESPERADA, BaseDeDatosUrl.normalizar(ESPERADA).jdbcUrl());
    }

    @Test
    void jdbcSinSslLoAgrega() {
        assertEquals(ESPERADA, BaseDeDatosUrl.normalizar(
                "jdbc:postgresql://aws-0-us-east-2.pooler.supabase.com:5432/postgres").jdbcUrl());
    }

    @Test
    void formatoDeSupabaseConUsuarioYClave() {
        var c = BaseDeDatosUrl.normalizar(
                "postgresql://postgres.tuproyectosupabase:mi%40clave@aws-0-us-east-2.pooler.supabase.com:5432/postgres");
        assertEquals(ESPERADA, c.jdbcUrl());
        assertEquals("postgres.tuproyectosupabase", c.usuario());
        assertEquals("mi@clave", c.clave());
    }

    @Test
    void soloElHostYConComillas() {
        assertEquals(ESPERADA, BaseDeDatosUrl.normalizar("aws-0-us-east-2.pooler.supabase.com").jdbcUrl());
        assertEquals(ESPERADA, BaseDeDatosUrl.normalizar(" \"postgres://aws-0-us-east-2.pooler.supabase.com\" ").jdbcUrl());
    }

    @Test
    void usuarioDeLaUrlSoloSiNoHayVariables() {
        String url = "postgresql://u:c@aws-0-us-east-2.pooler.supabase.com:5432/postgres";
        assertEquals("u", BaseDeDatosUrl.propiedades(Map.of("DATABASE_URL", url)).get("spring.datasource.username"));
        var conVariables = BaseDeDatosUrl.propiedades(Map.of("DATABASE_URL", url, "DATABASE_USER", "x", "DATABASE_PASSWORD", "y"));
        assertFalse(conVariables.containsKey("spring.datasource.username"));
        assertFalse(conVariables.containsKey("spring.datasource.password"));
        assertTrue(BaseDeDatosUrl.propiedades(Map.of()).isEmpty());
    }
}
