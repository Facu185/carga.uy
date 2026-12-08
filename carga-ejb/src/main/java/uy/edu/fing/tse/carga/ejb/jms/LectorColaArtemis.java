package uy.edu.fing.tse.carga.ejb.jms;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cuantos mensajes esperan en una cola del broker Artemis compartido (ADR-0027), leidos por Jolokia, la API
 * HTTP de gestion de Artemis. Todas las replicas del central leen el mismo numero, asi el umbral de
 * saturacion de ADR-0008 es global y no uno por replica.
 * Devuelve -1 cuando no se puede medir (broker caido, credenciales, timeout): el monitor no rechaza por eso.
 */
class LectorColaArtemis {

    private static final Pattern ESTADO = Pattern.compile("\"status\"\\s*:\\s*(\\d+)");
    private static final Pattern CANTIDAD = Pattern.compile("\"MessageCount\"\\s*:\\s*(\\d+)");

    private final URI jolokia;
    private final String autorizacion;
    private final String pedido;
    private final Duration timeout;
    private final HttpClient http;

    LectorColaArtemis(URI jolokia, String usuario, String password, String cola, Duration timeout) {
        this.jolokia = jolokia;
        this.autorizacion = "Basic " + Base64.getEncoder()
            .encodeToString((usuario + ":" + password).getBytes(StandardCharsets.UTF_8));
        // broker=* : no depende del nombre del broker; la cola JMS es anycast y se llama igual que su direccion
        this.pedido = "{\"type\":\"read\",\"attribute\":\"MessageCount\",\"mbean\":\"org.apache.activemq.artemis:"
            + "broker=*,component=addresses,address=\\\"" + cola + "\\\",subcomponent=queues,"
            + "routing-type=\\\"anycast\\\",queue=\\\"" + cola + "\\\"\"}";
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    static LectorColaArtemis desdeEntorno(String cola) {
        return new LectorColaArtemis(
            URI.create(entorno("ARTEMIS_JOLOKIA_URL", "http://artemis:8161/console/jolokia")),
            // Mismos default que docker-compose.yml y configure.cli
            entorno("ARTEMIS_USUARIO", "artemis"), entorno("ARTEMIS_PASSWORD", "artemis-solo-desarrollo"),
            // Corto: el pedido de ingesta que mide espera a lo sumo esto (MonitorColaPosiciones)
            cola, Duration.ofMillis(500));
    }

    long pendientes() {
        try {
            HttpRequest solicitud = HttpRequest.newBuilder(jolokia)
                .timeout(timeout)
                .header("Authorization", autorizacion)
                // Artemis valida el Origin de Jolokia (CORS, etc/jolokia-access.xml); localhost esta permitido
                .header("Origin", "http://localhost")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(pedido))
                .build();
            HttpResponse<String> respuesta = http.send(solicitud, HttpResponse.BodyHandlers.ofString());
            return respuesta.statusCode() == 200 ? contar(respuesta.body()) : -1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Jolokia responde 200 aunque falle la lectura: el estado real viene en el JSON. Sin la cola, value es {}
     * y se informa -1 (no se puede medir), no 0: con un nombre mal configurado la saturacion quedaria apagada.
     */
    static long contar(String cuerpo) {
        Matcher estado = ESTADO.matcher(cuerpo);
        if (!estado.find() || !"200".equals(estado.group(1))) {
            return -1;
        }
        long total = -1;
        Matcher cantidad = CANTIDAD.matcher(cuerpo);
        while (cantidad.find()) {
            total = Math.max(total, 0) + Long.parseLong(cantidad.group(1));
        }
        return total;
    }

    private static String entorno(String variable, String porDefecto) {
        String v = System.getenv(variable);
        return v == null || v.isBlank() ? porDefecto : v.trim();
    }
}
