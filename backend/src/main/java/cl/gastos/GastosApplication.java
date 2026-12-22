package cl.gastos;

import cl.gastos.config.BaseDeDatosUrl;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.Map;

@SpringBootApplication
public class GastosApplication {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(GastosApplication.class);
        // DATABASE_URL puede venir como jdbc:, postgresql://, postgres:// o solo el host: se normaliza aquí.
        // Las propiedades de sistema tienen prioridad sobre application.yml.
        Map<String, Object> props = BaseDeDatosUrl.propiedades(System.getenv());
        props.forEach((k, v) -> System.setProperty(k, String.valueOf(v)));
        app.run(args);
    }
}
