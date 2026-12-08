package uy.edu.fing.tse.carga.ejb.arranque;

import org.junit.jupiter.api.Test;
import uy.edu.fing.tse.carga.ejb.modelo.CuentaInterna;
import uy.edu.fing.tse.carga.ejb.modelo.Rol;
import uy.edu.fing.tse.carga.ejb.persistencia.CuentaInternaDAO;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Varias replicas del central pueden arrancar a la vez contra una base vacia.
 * Escrita antes del cambio; pendiente de ejecucion por prohibicion de builds.
 */
class InicializadorAdminTest {

    /** Fake: base vacia al consultar; la insercion no atomica queda prohibida. */
    private static class DaoFalso extends CuentaInternaDAO {
        final long cuentas;
        final boolean ganaLaCarrera;
        final List<CuentaInterna> creadas = new ArrayList<>();

        DaoFalso(long cuentas, boolean ganaLaCarrera) {
            this.cuentas = cuentas;
            this.ganaLaCarrera = ganaLaCarrera;
        }

        @Override
        public long contar() {
            return cuentas;
        }

        @Override
        public boolean guardarSiNoHayCuentas(CuentaInterna cuenta) {
            if (ganaLaCarrera) {
                creadas.add(cuenta);
            }
            return ganaLaCarrera;
        }

        @Override
        public CuentaInterna guardar(CuentaInterna cuenta) {
            throw new AssertionError("el alta inicial debe usar la operacion atomica");
        }
    }

    private static InicializadorAdmin con(CuentaInternaDAO dao) {
        InicializadorAdmin inicializador = new InicializadorAdmin();
        inicializador.dao = dao;
        return inicializador;
    }

    @Test
    void laReplicaQueGanaCreaElAdministradorConLaOperacionAtomica() {
        DaoFalso dao = new DaoFalso(0, true);

        con(dao).crearSiHaceFalta("  admin ", "clave-sintetica");

        assertEquals(1, dao.creadas.size());
        assertEquals("admin", dao.creadas.get(0).getNombreUsuario());
        assertEquals(Rol.ADMINISTRADOR, dao.creadas.get(0).getRol());
    }

    @Test
    void siOtraReplicaYaLoCreoNoFallaNiDuplica() {
        DaoFalso dao = new DaoFalso(0, false);

        assertDoesNotThrow(() -> con(dao).crearSiHaceFalta("admin", "clave-sintetica"));
        assertTrue(dao.creadas.isEmpty());
    }

    @Test
    void siOtraReplicaYaLoCreoLoDejaEnElLog() {
        List<LogRecord> registros = new ArrayList<>();
        Handler captura = new Handler() {
            @Override public void publish(LogRecord registro) { registros.add(registro); }
            @Override public void flush() { }
            @Override public void close() { }
        };
        Logger log = Logger.getLogger(InicializadorAdmin.class.getName());
        log.addHandler(captura);
        try {
            con(new DaoFalso(0, false)).crearSiHaceFalta("admin", "clave-sintetica");
        } finally {
            log.removeHandler(captura);
        }

        assertTrue(registros.stream().anyMatch(r -> r.getLevel() == Level.INFO
                && r.getMessage().contains("otra replica")), "debe registrar que otra replica gano la carrera");
    }

    @Test
    void conCuentasExistentesNoIntentaCrearNada() {
        DaoFalso dao = new DaoFalso(1, true);

        con(dao).crearSiHaceFalta("admin", "clave-sintetica");

        assertTrue(dao.creadas.isEmpty());
    }

    @Test
    void sinVariablesDeEntornoNoCreaNada() {
        DaoFalso dao = new DaoFalso(0, true);

        con(dao).crearSiHaceFalta(null, " ");

        assertTrue(dao.creadas.isEmpty());
    }
}
