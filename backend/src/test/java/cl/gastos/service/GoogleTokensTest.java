package cl.gastos.service;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Comprobantes firmados con una clave inventada: no usa internet ni cuentas reales. */
class GoogleTokensTest {

    private static final String CLIENTE = "lukas-prueba.apps.googleusercontent.com";
    private static final RSAKey CLAVE = nueva("k1");
    private final GoogleTokens google = new GoogleTokens(CLIENTE, new ImmutableJWKSet<>(new JWKSet(CLAVE.toPublicJWK())));

    private static RSAKey nueva(String id) {
        try { return new RSAKeyGenerator(2048).keyID(id).generate(); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static JWTClaimsSet datos(Consumer<JWTClaimsSet.Builder> cambio) {
        var b = new JWTClaimsSet.Builder().issuer("https://accounts.google.com").audience(CLIENTE).subject("sub-ana")
                .claim("email", "Ana.Prueba@gmail.com").claim("email_verified", true)
                .issueTime(new Date()).expirationTime(new Date(System.currentTimeMillis() + 3_600_000));
        cambio.accept(b);
        return b.build();
    }

    private static String firmar(RSAKey clave, Consumer<JWTClaimsSet.Builder> cambio) throws Exception {
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(clave.getKeyID()).build(), datos(cambio));
        jwt.sign(new RSASSASigner(clave));
        return jwt.serialize();
    }

    @Test
    void aceptaUnComprobanteValido() throws Exception {
        assertEquals(new GoogleTokens.Cuenta("sub-ana", "ana.prueba@gmail.com"), google.verificar(firmar(CLAVE, b -> {})).orElseThrow());
    }

    @Test
    void rechazaLoQueNoEsDeGoogleONoEsParaLukas() throws Exception {
        assertTrue(google.verificar(firmar(CLAVE, b -> b.audience("otra-app"))).isEmpty(), "otra app");
        assertTrue(google.verificar(firmar(CLAVE, b -> b.issuer("https://malo.example"))).isEmpty(), "otro emisor");
        assertTrue(google.verificar(firmar(CLAVE, b -> b.expirationTime(new Date(System.currentTimeMillis() - 600_000)))).isEmpty(), "vencido");
        assertTrue(google.verificar(firmar(CLAVE, b -> b.claim("email_verified", false))).isEmpty(), "sin verificar");
        assertTrue(google.verificar(firmar(CLAVE, b -> b.claim("email_verified", null))).isEmpty(), "sin el dato");
        assertTrue(google.verificar(firmar(CLAVE, b -> b.claim("email", "ana@empresa.cl"))).isEmpty(), "no es Gmail");
        assertTrue(google.verificar(firmar(nueva("k1"), b -> {})).isEmpty(), "firmado por otro");
        assertTrue(google.verificar(new PlainJWT(datos(b -> {})).serialize()).isEmpty(), "sin firma");
        var hmac = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("k1").build(), datos(b -> {}));
        hmac.sign(new MACSigner(CLAVE.toRSAPublicKey().getEncoded()));
        assertTrue(google.verificar(hmac.serialize()).isEmpty(), "algoritmo cambiado");
        for (String malo : new String[]{null, "", "abc", "a.b.c", "x".repeat(9_000)}) assertTrue(google.verificar(malo).isEmpty());
    }

    @Test
    void siGoogleNoRespondeNoDiceQueLaCuentaEsMala() throws Exception {
        String token = firmar(CLAVE, b -> {});
        var caido = new GoogleTokens(CLIENTE, (selector, ctx) -> { throw new KeySourceException("caído"); });
        assertThrows(GoogleTokens.NoDisponible.class, () -> caido.verificar(token));
        assertThrows(GoogleTokens.NoDisponible.class, () -> new GoogleTokens(" ", null).verificar(token));
    }
}
