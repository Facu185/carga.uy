package uy.edu.fing.tse.carga.ejb.jms;

import jakarta.annotation.PostConstruct;
import jakarta.ejb.ConcurrencyManagement;
import jakarta.ejb.ConcurrencyManagementType;
import jakarta.ejb.EJB;
import jakarta.ejb.Singleton;
import jakarta.ejb.Startup;
import jakarta.ejb.TransactionAttribute;
import jakarta.ejb.TransactionAttributeType;
import uy.edu.fing.tse.carga.api.contract.service.MetricasLocal;

import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Logger;

/**
 * Saturacion de la ingesta de posiciones (ADR-0008) medida en el broker compartido (ADR-0027): todas las
 * replicas del central ven la misma profundidad de cola_posiciones y aplican el mismo umbral.
 */
@Singleton
@Startup
@ConcurrencyManagement(ConcurrencyManagementType.BEAN)
@TransactionAttribute(TransactionAttributeType.NOT_SUPPORTED)
public class MonitorColaPosiciones {

    static final String METRICA = "carga_tracking_cola_pendientes";
    static final String METRICA_SATURADA = "carga_tracking_saturada";
    private static final String COLA = "cola_posiciones";
    private static final Logger LOG = Logger.getLogger(MonitorColaPosiciones.class.getName());

    @EJB
    MetricasLocal metricas;

    LectorColaArtemis lector;
    private volatile boolean avisado;
    private long umbralAlto;
    private long umbralBajo;
    private long cacheMs;
    private int reintentarEnSegundos;
    // Una sola medicion a la vez; los demas pedidos leen el ultimo estado sin esperar al broker.
    private final ReentrantLock midiendo = new ReentrantLock();
    private volatile boolean saturada;
    private volatile long leidoEnMs;
    private volatile boolean medido;

    @PostConstruct
    void registrar() {
        if (lector == null) {
            lector = LectorColaArtemis.desdeEntorno(COLA);
        }
        configurar(entero("TRACKING_COLA_UMBRAL_ALTO", 18000), entero("TRACKING_COLA_UMBRAL_BAJO", 9000),
            1000, entero("TRACKING_REINTENTAR_SEG", 30));
        metricas.registrarMedidor(METRICA, this::pendientes);
        metricas.registrarMedidor(METRICA_SATURADA, () -> saturada() ? 1 : 0);
        LOG.info("Saturacion de la ingesta: se rechaza desde " + umbralAlto + " pendientes y se vuelve a"
            + " aceptar en " + umbralBajo + " (Retry-After " + reintentarEnSegundos + " s)");
    }

    void configurar(long umbralAlto, long umbralBajo, long cacheMs, int reintentarEnSegundos) {
        this.umbralAlto = umbralAlto;
        this.umbralBajo = Math.min(umbralBajo, umbralAlto);
        this.cacheMs = cacheMs;
        this.reintentarEnSegundos = reintentarEnSegundos;
    }

    /**
     * Se llama en cada pedido de ingesta. Medir consulta el broker por red: lo hace un solo pedido por
     * segundo y, si el broker tarda, los demas responden con el ultimo estado conocido en vez de esperar.
     */
    public boolean saturada() {
        long ahora = ahoraMs();
        if ((!medido || ahora - leidoEnMs >= cacheMs) && midiendo.tryLock()) {
            try {
                if (!medido || ahora - leidoEnMs >= cacheMs) {
                    actualizarEstado(pendientes());
                    leidoEnMs = ahora;
                    medido = true;
                }
            } finally {
                midiendo.unlock();
            }
        }
        return saturada;
    }

    public int reintentarEnSegundos() {
        return reintentarEnSegundos;
    }

    private void actualizarEstado(long pendientes) {
        if (pendientes < 0) {
            return;
        }
        if (!saturada && pendientes >= umbralAlto) {
            saturada = true;
            LOG.warning("Ingesta de posiciones SATURADA: " + pendientes + " pendientes (umbral " + umbralAlto
                + "). Se responde 503 hasta bajar a " + umbralBajo + ".");
        } else if (saturada && pendientes <= umbralBajo) {
            saturada = false;
            LOG.warning("Ingesta de posiciones normalizada: " + pendientes + " pendientes. Se vuelve a aceptar.");
        }
    }

    long ahoraMs() {
        return System.nanoTime() / 1_000_000;
    }

    long pendientes() {
        long pendientes = lector == null ? -1 : lector.pendientes();
        if (pendientes < 0 && !avisado) {
            avisado = true;
            LOG.warning("No se pudo leer la cola " + COLA + " en el broker (Jolokia): " + METRICA
                + " informa -1 y no se rechaza por saturacion. Revisar ARTEMIS_JOLOKIA_URL y credenciales.");
        } else if (pendientes >= 0) {
            avisado = false;
        }
        return pendientes;
    }

    private static int entero(String variable, int porDefecto) {
        String v = System.getenv(variable);
        try {
            return v == null || v.isBlank() ? porDefecto : Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return porDefecto;
        }
    }
}
