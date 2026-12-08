package uy.edu.fing.tse.carga.ejb.jms;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Jolokia sintetico en 127.0.0.1: no usa el broker real ni credenciales reales.
 * Escrita antes de LectorColaArtemis; pendiente de ejecucion por prohibicion de builds.
 */
class LectorColaArtemisTest {

    private HttpServer servidor;

    @AfterEach
    void detener() {
        if (servidor != null) {
            servidor.stop(0);
        }
    }

    @Test
    void leeLaProfundidadDeLaColaEnElBrokerCompartido() throws Exception {
        var pedido = new AtomicReference<String>();
        var autorizacion = new AtomicReference<String>();
        var origen = new AtomicReference<String>();
        iniciar(e -> {
            pedido.set(new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            autorizacion.set(e.getRequestHeaders().getFirst("Authorization"));
            origen.set(e.getRequestHeaders().getFirst("Origin"));
            responder(e, 200, """
                {"request":{"type":"read"},"value":{"org.apache.activemq.artemis:broker=\\"0.0.0.0\\",component=addresses,\
                address=\\"cola_posiciones\\",subcomponent=queues,routing-type=\\"anycast\\",queue=\\"cola_posiciones\\"":\
                {"MessageCount":1234}},"timestamp":1,"status":200}""");
        });

        assertEquals(1234, lector(Duration.ofSeconds(2)).pendientes());

        assertEquals("Basic " + Base64.getEncoder().encodeToString("usuario-sintetico:clave-sintetica"
                .getBytes(StandardCharsets.UTF_8)), autorizacion.get());
        assertNotNull(origen.get(), "Jolokia de Artemis exige Origin (CORS)");
        assertTrue(pedido.get().contains("\"type\":\"read\""));
        assertTrue(pedido.get().contains("\"attribute\":\"MessageCount\""));
        assertTrue(pedido.get().contains("queue=\\\"cola_posiciones\\\""), pedido.get());
    }

    /**
     * Sin la cola (nombre mal configurado, broker equivocado) no se puede medir: informar 0 dejaria la
     * saturacion apagada para siempre y sin aviso. Los MDB crean la cola al desplegar.
     */
    @Test
    void siLaColaNoExisteNoSePuedeMedir() throws Exception {
        iniciar(e -> responder(e, 200, "{\"request\":{},\"value\":{},\"timestamp\":1,\"status\":200}"));

        assertEquals(-1, lector(Duration.ofSeconds(2)).pendientes());
    }

    @Test
    void unaColaVaciaInformaCero() throws Exception {
        iniciar(e -> responder(e, 200, "{\"value\":{\"cola\":{\"MessageCount\":0}},\"status\":200}"));

        assertEquals(0, lector(Duration.ofSeconds(2)).pendientes());
    }

    @Test
    void siJolokiaInformaUnErrorNoSePuedeMedir() throws Exception {
        iniciar(e -> responder(e, 200, "{\"error_type\":\"javax.management.InstanceNotFoundException\","
                + "\"error\":\"sin mbean\",\"status\":404}"));

        assertEquals(-1, lector(Duration.ofSeconds(2)).pendientes());
    }

    @Test
    void siLasCredencialesNoSonValidasNoSePuedeMedir() throws Exception {
        iniciar(e -> responder(e, 401, ""));

        assertEquals(-1, lector(Duration.ofSeconds(2)).pendientes());
    }

    @Test
    void siElBrokerNoEstaDisponibleNoSePuedeMedir() throws Exception {
        int puertoLibre;
        try (var socket = new ServerSocket(0)) {
            puertoLibre = socket.getLocalPort();
        }
        var lector = new LectorColaArtemis(URI.create("http://127.0.0.1:" + puertoLibre + "/console/jolokia"),
                "usuario-sintetico", "clave-sintetica", "cola_posiciones", Duration.ofSeconds(2));

        assertEquals(-1, lector.pendientes());
    }

    @Test
    void siElBrokerTardaNoBloqueaLaIngestaMasQueElTimeout() throws Exception {
        iniciar(e -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException interrumpido) {
                Thread.currentThread().interrupt();
            }
            responder(e, 200, "{\"value\":{\"x\":{\"MessageCount\":1}},\"status\":200}");
        });

        long inicio = System.nanoTime();
        assertEquals(-1, lector(Duration.ofMillis(300)).pendientes());
        assertTrue(Duration.ofNanos(System.nanoTime() - inicio).toMillis() < 2500, "debe respetar el timeout");
    }

    private interface Manejador {
        void manejar(HttpExchange e) throws IOException;
    }

    private void iniciar(Manejador manejador) throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/console/jolokia", e -> {
            try {
                manejador.manejar(e);
            } finally {
                e.close();
            }
        });
        servidor.start();
    }

    private LectorColaArtemis lector(Duration timeout) {
        return new LectorColaArtemis(URI.create("http://127.0.0.1:" + servidor.getAddress().getPort() + "/console/jolokia"),
                "usuario-sintetico", "clave-sintetica", "cola_posiciones", timeout);
    }

    private static void responder(HttpExchange e, int estado, String cuerpo) throws IOException {
        byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
        e.sendResponseHeaders(estado, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (var salida = e.getResponseBody()) {
                salida.write(bytes);
            }
        }
    }
}
