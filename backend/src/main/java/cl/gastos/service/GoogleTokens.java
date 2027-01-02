package cl.gastos.service;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.MalformedURLException;
import java.net.URI;
import java.text.ParseException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Revisa el comprobante de identidad (ID token) que Google le entrega a la app: firma de Google, hecho para Lukas
 * (aud), emisor, vencimiento y correo verificado. Nunca se registra ni se guarda el comprobante.
 * Solo se aceptan correos @gmail.com: en otros dominios Google no garantiza de quién es el correo hoy.
 */
@Service
public class GoogleTokens {

    private static final String CLAVES_GOOGLE = "https://www.googleapis.com/oauth2/v3/certs";
    private static final List<String> EMISORES = List.of("https://accounts.google.com", "accounts.google.com");

    public record Cuenta(String sub, String correo) {}

    /** No se pudo preguntar a Google, o falta configurar el ID de cliente: no es culpa de quien intenta entrar. */
    public static class NoDisponible extends RuntimeException {
        NoDisponible(String motivo) { super(motivo); }
    }

    private final DefaultJWTProcessor<SecurityContext> procesador;

    @Autowired
    public GoogleTokens(@Value("${app.google-client-id:}") String clienteId) throws MalformedURLException {
        this(clienteId, JWKSourceBuilder.create(URI.create(CLAVES_GOOGLE).toURL()).retrying(true).build());
    }

    GoogleTokens(String clienteId, JWKSource<SecurityContext> claves) {
        if (clienteId == null || clienteId.isBlank()) {
            procesador = null;
            return;
        }
        procesador = new DefaultJWTProcessor<>();
        procesador.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, claves));
        procesador.setJWTClaimsSetVerifier(new DefaultJWTClaimsVerifier<>(clienteId.strip(), null, Set.of("sub", "email", "iss", "exp")));
    }

    /** Cuenta de Google dueña del comprobante; vacío si no es válido. */
    public Optional<Cuenta> verificar(String idToken) {
        if (procesador == null) throw new NoDisponible("Falta GOOGLE_CLIENT_ID");
        if (idToken == null || idToken.isBlank() || idToken.length() > 8_000) return Optional.empty();
        try {
            JWTClaimsSet c = procesador.process(idToken.strip(), null);
            String correo = c.getStringClaim("email").toLowerCase(Locale.ROOT);
            if (!EMISORES.contains(c.getIssuer()) || !Boolean.TRUE.equals(c.getBooleanClaim("email_verified"))
                    || !correo.endsWith("@gmail.com") || c.getSubject().isBlank()) return Optional.empty();
            return Optional.of(new Cuenta(c.getSubject(), correo));
        } catch (KeySourceException e) {
            throw new NoDisponible("No se pudieron leer las claves públicas de Google");
        } catch (ParseException | BadJOSEException | JOSEException e) {
            return Optional.empty();
        }
    }
}
