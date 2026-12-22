package cl.gastos.config;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cuenta los intentos con API key incorrecta por IP, en memoria (Render Free tiene una sola instancia).
 * Con {@link #MAX_FALLOS} fallos dentro de {@link #VENTANA}, la IP queda bloqueada hasta que termina la ventana.
 */
class IntentosFallidos {

    static final int MAX_FALLOS = 10;
    static final Duration VENTANA = Duration.ofMinutes(15);
    private static final int MAX_IPS = 10_000;   // tope de memoria ante muchas IPs distintas

    private record Ventana(long inicio, int fallos) {}

    private final Clock reloj;
    private final Map<String, Ventana> porIp = new ConcurrentHashMap<>();

    IntentosFallidos(Clock reloj) {
        this.reloj = reloj;
    }

    boolean bloqueada(String ip) {
        Ventana v = porIp.get(ip);
        if (v == null) return false;
        if (vencida(v)) {
            porIp.remove(ip, v);
            return false;
        }
        return v.fallos() >= MAX_FALLOS;
    }

    void registrar(String ip) {
        if (porIp.size() >= MAX_IPS) limpiar();
        long ahora = reloj.millis();
        porIp.compute(ip, (k, v) -> v == null || vencida(v) ? new Ventana(ahora, 1) : new Ventana(v.inicio(), v.fallos() + 1));
    }

    private boolean vencida(Ventana v) {
        return reloj.millis() - v.inicio() >= VENTANA.toMillis();
    }

    private void limpiar() {
        porIp.values().removeIf(this::vencida);
        if (porIp.size() >= MAX_IPS) porIp.clear();
    }
}
