package uy.edu.fing.tse.carga.ejb.persistencia;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Dos replicas del central dan de alta el administrador inicial a la vez contra una base vacia.
 * Ejecuta en PostgreSQL real el mismo protocolo que CuentaInternaDAO.guardarSiNoHayCuentas
 * (bloqueo consultivo, conteo e insercion en una transaccion), con fixture minimo temporal:
 * NO prueba el mapeo Hibernate ni las migraciones. Pendiente de ejecucion por prohibicion de builds.
 */
@Tag("integracion")
class AltaInicialConcurrentePostgresTest {

    private static GenericContainer<?> postgres;
    private ExecutorService otraReplica;

    @BeforeAll static void preparar() {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "requiere Docker");
        postgres = new GenericContainer<>(DockerImageName.parse("postgis/postgis:17-3.5"))
                .withCreateContainerCmdModifier(c -> c.withPlatform("linux/amd64"))
                .withEnv("POSTGRES_DB", "alta").withEnv("POSTGRES_USER", "alta")
                .withEnv("POSTGRES_PASSWORD", "clave-sintetica").withExposedPorts(5432)
                .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\n", 2)
                        .withStartupTimeout(Duration.ofMinutes(3)));
        postgres.start();
    }

    @AfterAll static void cerrar() { if (postgres != null) postgres.stop(); }

    @BeforeEach void baseVacia() throws Exception {
        otraReplica = Executors.newSingleThreadExecutor();
        try (var c = conexion(); var s = c.createStatement()) {
            s.execute("DROP TABLE IF EXISTS cuenta_interna");
            s.execute("CREATE TABLE cuenta_interna (id BIGSERIAL PRIMARY KEY, nombre_usuario VARCHAR(100) NOT NULL UNIQUE)");
        }
    }

    @Test void laSegundaReplicaEsperaYVeLaCuentaCreadaSinFallar() throws Exception {
        try (Connection primera = conexion()) {
            primera.setAutoCommit(false);
            assertTrue(altaConBloqueo(primera), "la primera replica crea el administrador");

            Future<Boolean> segunda = otraReplica.submit(() -> {
                try (Connection c = conexion()) {
                    c.setAutoCommit(false);
                    boolean creada = altaConBloqueo(c);
                    c.commit();
                    return creada;
                }
            });

            esperarBloqueoPendiente();
            assertFalse(segunda.isDone(), "la segunda replica debe esperar el bloqueo, no leer la base vacia");

            primera.commit();
            assertFalse(segunda.get(10, TimeUnit.SECONDS), "la segunda replica ve la cuenta y no inserta");
        } finally {
            otraReplica.shutdownNow();
        }
        assertEquals(1, cuentas());
    }

    /** Contraste: sin el bloqueo, la segunda replica lee la base vacia y viola la unicidad (lo que se corrigio). */
    @Test void sinElBloqueoLaSegundaReplicaViolaLaUnicidad() throws Exception {
        try (Connection primera = conexion()) {
            primera.setAutoCommit(false);
            assertTrue(altaSinBloqueo(primera));

            Future<Boolean> segunda = otraReplica.submit(() -> {
                try (Connection c = conexion()) {
                    c.setAutoCommit(false);
                    return altaSinBloqueo(c);
                }
            });

            esperarInsercionBloqueada();
            primera.commit();
            ExecutionException error = assertThrows(ExecutionException.class, () -> segunda.get(10, TimeUnit.SECONDS));
            SQLException causa = assertInstanceOf(SQLException.class, error.getCause());
            assertEquals("23505", causa.getSQLState(), "unique_violation");
        } finally {
            otraReplica.shutdownNow();
        }
        assertEquals(1, cuentas());
    }

    /** Mismo protocolo que CuentaInternaDAO.guardarSiNoHayCuentas, con su SQL y su espacio de bloqueo. */
    private static boolean altaConBloqueo(Connection c) throws SQLException {
        try (var bloqueo = c.prepareStatement(CuentaInternaDAO.SQL_BLOQUEO_ALTA_INICIAL)) {
            bloqueo.setInt(1, CuentaInternaDAO.ESPACIO_ALTA_INICIAL);
            bloqueo.setInt(2, 0);
            bloqueo.executeQuery().close();
        }
        return altaSinBloqueo(c);
    }

    private static boolean altaSinBloqueo(Connection c) throws SQLException {
        try (var s = c.createStatement(); var r = s.executeQuery("SELECT count(*) FROM cuenta_interna")) {
            r.next();
            if (r.getLong(1) > 0) {
                return false;
            }
            s.executeUpdate("INSERT INTO cuenta_interna (nombre_usuario) VALUES ('admin')");
            return true;
        }
    }

    private static void esperarBloqueoPendiente() throws Exception {
        esperarHasta("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted");
    }

    private static void esperarInsercionBloqueada() throws Exception {
        esperarHasta("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query LIKE 'INSERT INTO cuenta_interna%'");
    }

    private static void esperarHasta(String consultaConteo) throws Exception {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        try (var c = conexion(); var s = c.createStatement()) {
            while (System.nanoTime() < limite) {
                try (var r = s.executeQuery(consultaConteo)) {
                    r.next();
                    if (r.getLong(1) > 0) {
                        return;
                    }
                }
                Thread.sleep(50);
            }
        }
        fail("la segunda replica no quedo esperando: " + consultaConteo);
    }

    private static long cuentas() throws Exception {
        try (var c = conexion(); var s = c.createStatement(); var r = s.executeQuery("SELECT count(*) FROM cuenta_interna")) {
            r.next();
            return r.getLong(1);
        }
    }

    private static Connection conexion() throws Exception {
        return DriverManager.getConnection("jdbc:postgresql://" + postgres.getHost() + ":"
                + postgres.getMappedPort(5432) + "/alta", "alta", "clave-sintetica");
    }
}
