package uy.edu.fing.tse.carga.ejb.jms;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class MonitorColaPosicionesTest {

    private long pendientes;
    private int lecturas;
    private long reloj;
    private MonitorColaPosiciones monitor;

    @BeforeEach
    void preparar() {
        pendientes = 0;
        lecturas = 0;
        reloj = 0;
        monitor = new MonitorColaPosiciones() {
            @Override
            long pendientes() {
                lecturas++;
                return pendientes;
            }

            @Override
            long ahoraMs() {
                return reloj;
            }
        };
        monitor.configurar(100, 50, 1000, 30);
    }

    @Test
    void porDebajoDelUmbralNoEstaSaturada() {
        pendientes = 99;
        assertFalse(monitor.saturada());
    }

    @Test
    void alLlegarAlUmbralAltoSeSatura() {
        pendientes = 100;
        assertTrue(monitor.saturada());
        assertEquals(30, monitor.reintentarEnSegundos());
    }

    @Test
    void saturadaSigueRechazandoHastaBajarAlUmbralBajo() {
        pendientes = 150;
        assertTrue(monitor.saturada());

        pendientes = 70;
        avanzar();
        assertTrue(monitor.saturada());

        pendientes = 50;
        avanzar();
        assertFalse(monitor.saturada());

        pendientes = 70;
        avanzar();
        assertFalse(monitor.saturada());
    }

    @Test
    void siNoSePuedeMedirNoRechaza() {
        pendientes = -1;
        assertFalse(monitor.saturada());
    }

    @Test
    void siNoSePuedeMedirMantieneElEstadoAnterior() {
        pendientes = 150;
        assertTrue(monitor.saturada());
        pendientes = -1;
        avanzar();
        assertTrue(monitor.saturada());
    }

    @Test
    void leeLaColaComoMuchoUnaVezPorSegundo() {
        monitor.saturada();
        monitor.saturada();
        reloj += 999;
        monitor.saturada();
        assertEquals(1, lecturas);

        reloj += 1;
        monitor.saturada();
        assertEquals(2, lecturas);
    }

    /**
     * La medicion consulta el broker por red: si el broker tarda, solo espera el pedido que mide y los demas
     * pedidos de ingesta responden con el ultimo estado conocido, sin hacer fila detras de el.
     */
    @Test
    void mientrasUnPedidoMideLosDemasNoEsperanAlBroker() throws Exception {
        var midiendo = new java.util.concurrent.CountDownLatch(1);
        var liberar = new java.util.concurrent.CountDownLatch(1);
        var lento = new MonitorColaPosiciones() {
            @Override
            long pendientes() {
                midiendo.countDown();
                try {
                    liberar.await(5, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return 150;
            }

            @Override
            long ahoraMs() {
                return reloj;
            }
        };
        lento.configurar(100, 50, 1000, 30);
        var otro = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var primero = otro.submit(lento::saturada);
            assertTrue(midiendo.await(5, java.util.concurrent.TimeUnit.SECONDS));

            long inicio = System.nanoTime();
            assertFalse(lento.saturada(), "sin medicion previa, el estado conocido es no saturada");
            assertTrue(System.nanoTime() - inicio < java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(500),
                "no debe esperar a la medicion en curso");

            liberar.countDown();
            assertTrue(primero.get(5, java.util.concurrent.TimeUnit.SECONDS), "el que midio ve la saturacion");
            assertTrue(lento.saturada(), "despues de medir, todos ven el estado nuevo");
        } finally {
            liberar.countDown();
            otro.shutdownNow();
        }
    }

    /** Con varias replicas, la profundidad sale del broker compartido (ADR-0027), no de un JMX local. */
    @Test
    void midePendientesEnElBrokerCompartido() {
        var real = new MonitorColaPosiciones();
        real.lector = new LectorColaArtemis(java.net.URI.create("http://127.0.0.1:1/console/jolokia"),
                "u", "p", "cola_posiciones", java.time.Duration.ofMillis(100)) {
            @Override
            long pendientes() {
                return 42;
            }
        };

        assertEquals(42, real.pendientes());
    }

    private void avanzar() {
        reloj += 1000;
    }
}
