package cl.gastos.config;

/** Expone el hash del filtro a los tests de otros paquetes. */
public final class ApiKeyFilterAcceso {
    private ApiKeyFilterAcceso() {}

    public static String sha256(String texto) {
        return ApiKeyFilter.sha256(texto);
    }
}
