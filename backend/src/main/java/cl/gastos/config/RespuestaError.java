package cl.gastos.config;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Respuesta de error JSON {"error": "..."} para los filtros (fuera de Spring MVC). */
final class RespuestaError {
    private RespuestaError() {}

    /** El mensaje es siempre un texto fijo del código: nunca datos del cliente ni de una excepción. */
    static void escribir(HttpServletResponse response, int estado, String mensaje) throws IOException {
        response.setStatus(estado);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"" + mensaje + "\"}");
    }
}
