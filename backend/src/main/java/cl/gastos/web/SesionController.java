package cl.gastos.web;

import cl.gastos.config.ApiKeyFilter;
import cl.gastos.model.Modelos.*;
import cl.gastos.repo.GastosRepository;
import cl.gastos.service.GoogleTokens;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Entrar con Google y, solo para el dueño, autorizar personas por su Gmail. */
@RestController
public class SesionController {

    private static final SecureRandom AZAR = new SecureRandom();

    private final GoogleTokens google;
    private final GastosRepository repo;
    private final ApiKeyFilter filtro;

    public SesionController(GoogleTokens google, GastosRepository repo, ApiKeyFilter filtro) {
        this.google = google;
        this.repo = repo;
        this.filtro = filtro;
    }

    /** Público (ver ApiKeyFilter): cambia el comprobante de Google por las claves de este teléfono. */
    @PostMapping("/api/entrar")
    public Sesion entrar(@RequestBody EntradaGoogle body) {
        GoogleTokens.Cuenta cuenta = cuenta(body);
        String api = clave(), notificaciones = clave(), chat = clave();
        Object[] u = repo.entrarConGoogle(cuenta.correo(), cuenta.sub(), ApiKeyFilter.sha256(api),
                ApiKeyFilter.sha256(notificaciones), ApiKeyFilter.sha256(chat)).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.FORBIDDEN, "Ese Gmail aún no está autorizado. Pide que te agreguen y vuelve a intentar"));
        filtro.olvidar((Integer) u[0]);
        return new Sesion((Integer) u[0], (String) u[1], api, notificaciones, chat);
    }

    /** ¿Quién soy? La app muestra "Personas" solo al dueño. */
    @GetMapping("/api/yo")
    public Persona yo(@RequestAttribute(ApiKeyFilter.USUARIO) int u) {
        return repo.personas().stream().filter(p -> p.id() == u).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Persona no encontrada"));
    }

    /** Quien ya usa Lukas con claves une su cuenta de Google para entrar con ella en el próximo teléfono. */
    @PostMapping("/api/yo/google")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void vincular(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @RequestBody EntradaGoogle body) {
        GoogleTokens.Cuenta cuenta = cuenta(body);
        try {
            if (!repo.vincularGoogle(u, cuenta.correo(), cuenta.sub()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya tienes una cuenta de Google vinculada");
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese Gmail ya es de otra persona");
        }
    }

    @GetMapping("/api/personas")
    public List<Persona> personas(@RequestAttribute(ApiKeyFilter.USUARIO) int u) {
        soloDueno(u);
        return repo.personas();
    }

    @PostMapping("/api/personas")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> agregar(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @RequestBody NuevaPersona body) {
        soloDueno(u);
        String nombre = nombre(body.nombre()), correo = correo(body.correo());
        try {
            return Map.of("id", repo.agregarPersona(nombre, correo));
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya hay una persona con ese nombre o ese Gmail");
        }
    }

    /** Autoriza (o cambia) el Gmail de alguien que ya existe. */
    @PutMapping("/api/personas/{id}/correo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cambiarCorreo(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @PathVariable int id, @RequestBody CambioCorreo body) {
        soloDueno(u);
        cambiar(id, correo(body.correo()));
    }

    /** Quita el acceso al instante. Sus movimientos no se borran. */
    @DeleteMapping("/api/personas/{id}/acceso")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void quitarAcceso(@RequestAttribute(ApiKeyFilter.USUARIO) int u, @PathVariable int id) {
        soloDueno(u);
        cambiar(id, null);
    }

    private void cambiar(int id, String correo) {
        try {
            if (!repo.cambiarCorreoPersona(id, correo))
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Persona no encontrada");
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese Gmail ya es de otra persona");
        }
        filtro.olvidar(id);
    }

    private GoogleTokens.Cuenta cuenta(EntradaGoogle body) {
        try {
            return google.verificar(body == null ? null : body.idToken()).orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google no confirmó esa cuenta. Usa un @gmail.com"));
        } catch (GoogleTokens.NoDisponible e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Entrar con Google no está disponible ahora");
        }
    }

    private static void soloDueno(int u) {
        if (u != ApiKeyFilter.DUENO) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo el dueño puede ver esto");
    }

    /** 32 bytes al azar en hexadecimal, igual que crear_claves_usuario. */
    private static String clave() {
        byte[] b = new byte[32];
        AZAR.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    /** "María José" → "maria_jose" (la base solo acepta minúsculas, números y _). */
    static String nombre(String texto) {
        String n = texto == null ? "" : Normalizer.normalize(texto.strip(), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("\\s+", "_");
        if (!n.matches("[a-z0-9_]{2,30}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nombre inválido: usa de 2 a 30 letras o números");
        return n;
    }

    static String correo(String texto) {
        String c = texto == null ? "" : texto.strip().toLowerCase(Locale.ROOT);
        if (!c.matches("[a-z0-9][a-z0-9.]{0,63}@gmail\\.com"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Escribe un correo @gmail.com");
        return c;
    }
}
