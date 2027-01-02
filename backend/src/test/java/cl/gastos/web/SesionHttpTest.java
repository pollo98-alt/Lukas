package cl.gastos.web;

import cl.gastos.config.ApiKeyFilterAcceso;
import cl.gastos.model.Modelos.Persona;
import cl.gastos.repo.GastosRepository;
import cl.gastos.service.GoogleTokens;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Entrar con Google y administrar personas, con Tomcat real. Las cuentas son inventadas. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.api-key=" + SesionHttpTest.DUENO, "app.api-key-anterior=",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)   // el límite por IP no pasa de una prueba a otra
class SesionHttpTest {

    static final String DUENO = "clave-del-dueno-para-tests-0123456789";
    private static final String ANA = "clave-de-ana-para-tests-0123456789";

    @LocalServerPort int puerto;
    @MockitoBean GastosRepository repo;
    @MockitoBean GoogleTokens google;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void datos() {
        when(repo.usuarioPorHashApi(ApiKeyFilterAcceso.sha256(ANA))).thenReturn(Optional.of(2));
        when(google.verificar("bueno")).thenReturn(Optional.of(new GoogleTokens.Cuenta("sub-ana", "ana@gmail.com")));
        when(google.verificar("caido")).thenThrow(mock(GoogleTokens.NoDisponible.class));
        when(repo.personas()).thenReturn(List.of(new Persona(1, "dueno", null, false, true), new Persona(2, "ana", "ana@gmail.com", true, true)));
    }

    private HttpResponse<String> pedir(String metodo, String ruta, String clave, String cuerpo) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta)).header("Content-Type", "application/json")
                .method(metodo, cuerpo == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(cuerpo));
        if (clave != null) b.header("X-API-Key", clave);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void entrarEntregaLasClavesYGuardaSoloSuHash() throws Exception {
        when(repo.entrarConGoogle(eq("ana@gmail.com"), eq("sub-ana"), anyString(), anyString(), anyString()))
                .thenReturn(Optional.of(new Object[]{2, "ana"}));
        var r = pedir("POST", "/api/entrar", null, "{\"idToken\":\"bueno\"}");
        assertEquals(200, r.statusCode(), r.body());
        var j = new ObjectMapper().readTree(r.body());
        assertEquals(2, j.get("usuarioId").asInt());
        var h = ArgumentCaptor.forClass(String.class);
        verify(repo).entrarConGoogle(anyString(), anyString(), h.capture(), h.capture(), h.capture());
        var claves = List.of(j.get("apiKey").asText(), j.get("tokenNotificaciones").asText(), j.get("tokenChat").asText());
        assertEquals(3, claves.stream().distinct().count());
        for (int i = 0; i < 3; i++) {
            assertTrue(claves.get(i).matches("[0-9a-f]{64}"));
            assertEquals(ApiKeyFilterAcceso.sha256(claves.get(i)), h.getAllValues().get(i));
        }
    }

    @Test
    void noEntraQuienNoCorresponde() throws Exception {
        when(repo.entrarConGoogle(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(Optional.empty());
        assertEquals(403, pedir("POST", "/api/entrar", null, "{\"idToken\":\"bueno\"}").statusCode());
        assertEquals(401, pedir("POST", "/api/entrar", null, "{\"idToken\":\"malo\"}").statusCode());
        assertEquals(503, pedir("POST", "/api/entrar", null, "{\"idToken\":\"caido\"}").statusCode());
        assertEquals(400, pedir("POST", "/api/entrar", null, "{no es json").statusCode());
        // Solo esa ruta exacta y ese método son públicos
        for (String ruta : List.of("/api/entrar/", "/api/entrar;x=1", "/api/%65ntrar", "/api/yo/google", "/api/personas"))
            assertEquals(401, pedir("POST", ruta, null, "{\"idToken\":\"bueno\"}").statusCode(), ruta);
        assertEquals(401, pedir("GET", "/api/entrar", null, null).statusCode());
    }

    @Test
    void entrarTieneLimiteDeIntentos() throws Exception {
        for (int i = 0; i < 10; i++) assertEquals(401, pedir("POST", "/api/entrar", null, "{\"idToken\":\"malo\"}").statusCode());
        assertEquals(429, pedir("POST", "/api/entrar", null, "{\"idToken\":\"bueno\"}").statusCode());
    }

    /** Entrar en un teléfono nuevo anula las claves del viejo: si ese queda en casa consultando, no debe bloquear el wifi. */
    @Test
    void unTelefonoConLaSesionCerradaNoBloqueaALosDemas() throws Exception {
        String vieja = "clave-anulada-de-ana-0123456789";
        when(repo.claveAnulada(ApiKeyFilterAcceso.sha256(vieja))).thenReturn(true);
        for (int i = 0; i < 25; i++) assertEquals(401, pedir("GET", "/api/yo", vieja, null).statusCode());
        assertEquals(200, pedir("GET", "/api/yo", ANA, null).statusCode());
    }

    @Test
    void fallarAlEntrarNoBloqueaElResto() throws Exception {
        for (int i = 0; i < 10; i++) pedir("POST", "/api/entrar", null, "{\"idToken\":\"malo\"}");
        assertEquals(429, pedir("POST", "/api/entrar", null, "{\"idToken\":\"malo\"}").statusCode());
        assertEquals(200, pedir("GET", "/api/yo", ANA, null).statusCode(), "los demás del mismo wifi siguen usando la app");
    }

    @Test
    void clavesInventadasNoImpidenEntrarConGoogle() throws Exception {
        for (int i = 0; i < 10; i++) assertEquals(401, pedir("GET", "/api/yo", "clave-inventada-" + i + "-0123456789", null).statusCode());
        assertEquals(429, pedir("GET", "/api/yo", ANA, null).statusCode(), "adivinar claves sigue bloqueando");
        assertEquals(401, pedir("POST", "/api/entrar", null, "{\"idToken\":\"malo\"}").statusCode());
    }

    @Test
    void soloElDuenoAdministraPersonas() throws Exception {
        assertEquals(403, pedir("GET", "/api/personas", ANA, null).statusCode());
        assertEquals(403, pedir("POST", "/api/personas", ANA, "{\"nombre\":\"x1\",\"correo\":\"x@gmail.com\"}").statusCode());
        assertEquals(403, pedir("PUT", "/api/personas/3/correo", ANA, "{\"correo\":\"x@gmail.com\"}").statusCode());
        assertEquals(403, pedir("DELETE", "/api/personas/3/acceso", ANA, null).statusCode());
        verify(repo, never()).agregarPersona(any(), any());
        verify(repo, never()).cambiarCorreoPersona(anyInt(), any());
        assertEquals(200, pedir("GET", "/api/personas", DUENO, null).statusCode());
        var yo = pedir("GET", "/api/yo", ANA, null).body();
        assertTrue(yo.contains("\"id\":2") && !yo.contains("dueno"), yo);
    }

    @Test
    void agregarPersonaLimpiaNombreYCorreo() throws Exception {
        when(repo.agregarPersona("maria_jose", "maria.jose@gmail.com")).thenReturn(5);
        assertEquals(201, pedir("POST", "/api/personas", DUENO, "{\"nombre\":\" María José \",\"correo\":\" Maria.Jose@Gmail.com \"}").statusCode());
        for (String malo : List.of("{}", "{\"nombre\":\"a\",\"correo\":\"a@gmail.com\"}", "{\"nombre\":\"ana\",\"correo\":\"ana@empresa.cl\"}",
                "{\"nombre\":\"ana\",\"correo\":\"ana+x@gmail.com\"}", "{\"nombre\":\"ana<b>\",\"correo\":\"ana@gmail.com\"}"))
            assertEquals(400, pedir("POST", "/api/personas", DUENO, malo).statusCode(), malo);
        when(repo.agregarPersona(eq("ana"), any())).thenThrow(new DuplicateKeyException("usuarios_nombre_key"));
        var r = pedir("POST", "/api/personas", DUENO, "{\"nombre\":\"ana\",\"correo\":\"ana@gmail.com\"}");
        assertEquals(409, r.statusCode());
        assertFalse(r.body().contains("usuarios_nombre_key"));
    }

    @Test
    void quitarAccesoCortaLaClaveAlInstante() throws Exception {
        assertEquals(200, pedir("GET", "/api/yo", ANA, null).statusCode());   // queda en la caché
        when(repo.cambiarCorreoPersona(2, null)).thenReturn(true);
        when(repo.usuarioPorHashApi(ApiKeyFilterAcceso.sha256(ANA))).thenReturn(Optional.empty());
        assertEquals(204, pedir("DELETE", "/api/personas/2/acceso", DUENO, null).statusCode());
        assertEquals(401, pedir("GET", "/api/yo", ANA, null).statusCode());
        assertEquals(404, pedir("DELETE", "/api/personas/99/acceso", DUENO, null).statusCode());
    }

    @Test
    void vincularMiGoogle() throws Exception {
        when(repo.vincularGoogle(2, "ana@gmail.com", "sub-ana")).thenReturn(true);
        assertEquals(204, pedir("POST", "/api/yo/google", ANA, "{\"idToken\":\"bueno\"}").statusCode());
        when(repo.vincularGoogle(2, "ana@gmail.com", "sub-ana")).thenReturn(false);
        assertEquals(409, pedir("POST", "/api/yo/google", ANA, "{\"idToken\":\"bueno\"}").statusCode());
    }
}
