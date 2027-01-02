package cl.gastos.repo;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.junit.jupiter.api.Assertions.*;

/** Entrar con Google contra PostgreSQL local y con el rol limitado (ver RepositorioPostgresTest). Personas inventadas. */
@EnabledIfEnvironmentVariable(named = "LUKAS_PG_PRUEBA", matches = "127\\.0\\.0\\.1:\\d+/lukas_prueba\\w*")
class PersonasPostgresTest {

    static final int ANA = 2, BETO = 3;
    final JdbcClient admin = JdbcClient.create(RepositorioPostgresTest.conexion("postgres"));
    final GastosRepository repo = new GastosRepository(JdbcClient.create(RepositorioPostgresTest.conexion("gastos_api")));

    @BeforeEach
    @AfterEach
    void limpiar() {
        admin.sql("delete from claves_usuario").update();
        admin.sql("delete from usuarios where id > 3").update();
        admin.sql("update usuarios set correo = null, google_sub = null").update();
    }

    private boolean entra(String correo, String sub, String marca) {
        return repo.entrarConGoogle(correo, sub, marca + "-a", marca + "-n", marca + "-c").isPresent();
    }

    private int porToken(String tipo, String hash) {
        return admin.sql("select count(*) from claves_usuario where tipo = :t and hash = :h and not revocada")
                .param("t", tipo).param("h", hash).query(Integer.class).single();
    }

    @Test
    void entraSoloElAutorizadoAunqueElCorreoTengaOtrosPuntos() {
        int id = repo.agregarPersona("persona_prueba", "ana.perez@gmail.com");
        assertFalse(entra("otra@gmail.com", "sub-x", "x"));
        assertFalse(entra("anaperez@gmail.com", "", "x"));
        assertEquals(id, repo.entrarConGoogle("anaperez@gmail.com", "sub-1", "t1-a", "t1-n", "t1-c").orElseThrow()[0]);
        assertEquals(id, repo.usuarioPorHashApi("t1-a").orElseThrow());
        assertEquals(1, porToken("notificaciones", "t1-n"));
        assertEquals(1, porToken("chat", "t1-c"));
        // Otra cuenta de Google con el mismo correo no entra: quedó atada a la primera
        assertFalse(entra("ana.perez@gmail.com", "sub-2", "x"));
    }

    @Test
    void entrarEnOtroTelefonoCierraElAnterior() {
        repo.agregarPersona("persona_prueba", "ana@gmail.com");
        assertTrue(entra("ana@gmail.com", "sub-1", "viejo"));
        assertTrue(entra("ana@gmail.com", "sub-1", "nuevo"));
        assertTrue(repo.usuarioPorHashApi("viejo-a").isEmpty());
        assertEquals(0, porToken("notificaciones", "viejo-n"));
        assertTrue(repo.claveAnulada("viejo-a"));
        assertFalse(repo.claveAnulada("nuevo-a"));
        assertFalse(repo.claveAnulada("nunca-existio"));
        assertTrue(repo.usuarioPorHashApi("nuevo-a").isPresent());
    }

    @Test
    void quitarElAccesoCortaTodoYSePuedeVolverAAutorizar() {
        int id = repo.agregarPersona("persona_prueba", "ana@gmail.com");
        assertTrue(entra("ana@gmail.com", "sub-1", "k1"));
        assertTrue(repo.cambiarCorreoPersona(id, null));
        assertTrue(repo.usuarioPorHashApi("k1-a").isEmpty());
        assertFalse(entra("ana@gmail.com", "sub-1", "k2"));
        var p = repo.personas().stream().filter(x -> x.id() == id).findFirst().orElseThrow();
        assertTrue(p.correo() == null && !p.vinculada() && !p.conAcceso());
        assertTrue(repo.cambiarCorreoPersona(id, "ana@gmail.com"));
        assertTrue(entra("ana@gmail.com", "sub-1", "k3"));
    }

    @Test
    void vincularNoAnulaLasClavesDeHoyYElDuenoNoSePuedeQuitar() {
        admin.sql("insert into claves_usuario (usuario_id, tipo, hash) values (2, 'api', 'de-hoy')").update();
        assertTrue(repo.vincularGoogle(ANA, "ana@gmail.com", "sub-1"));
        assertTrue(repo.usuarioPorHashApi("de-hoy").isPresent());
        assertFalse(repo.vincularGoogle(ANA, "otra@gmail.com", "sub-9"), "ya tenía una");
        assertThrows(DuplicateKeyException.class, () -> repo.vincularGoogle(BETO, "a.n.a@gmail.com", "sub-3"));
        assertThrows(DuplicateKeyException.class, () -> repo.agregarPersona("repetida", "a.na@gmail.com"));
        assertFalse(repo.cambiarCorreoPersona(1, null));
        assertFalse(repo.cambiarCorreoPersona(1, "ana2@gmail.com"));
        // Autorizar el Gmail de alguien con claves no le corta la app
        admin.sql("insert into claves_usuario (usuario_id, tipo, hash) values (3, 'api', 'beto-hoy')").update();
        assertTrue(repo.cambiarCorreoPersona(BETO, "beto@gmail.com"));
        assertTrue(repo.usuarioPorHashApi("beto-hoy").isPresent());
    }

    @Test
    void laBaseRechazaCorreosRaros() {
        for (String malo : new String[]{"ana@empresa.cl", "Ana@gmail.com", "@gmail.com", "ana@gmail.com "})
            assertThrows(DataIntegrityViolationException.class, () -> repo.agregarPersona("rara", malo), malo);
    }
}
