package uy.edu.fing.tse.carga.ejb.persistencia;

import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import uy.edu.fing.tse.carga.ejb.modelo.CuentaInterna;
import uy.edu.fing.tse.carga.ejb.modelo.Rol;

import java.util.List;
import java.util.Optional;

@Stateless
public class CuentaInternaDAO {

    /** Espacio del bloqueo consultivo del alta inicial ("ADMI"); distinto de los demas del sistema. */
    static final int ESPACIO_ALTA_INICIAL = 0x41444d49;

    /** Visibles en el paquete: AltaInicialConcurrentePostgresTest ejecuta este mismo SQL en PostgreSQL real. */
    static final String SQL_BLOQUEO_ALTA_INICIAL = "select count(*) from pg_advisory_xact_lock(?, ?)";

    @PersistenceContext(unitName = "cargaPU")
    EntityManager em;

    public Optional<CuentaInterna> buscarPorUsuario(String nombreUsuario) {
        return em.createQuery("select c from CuentaInterna c where c.nombreUsuario = :u", CuentaInterna.class)
                .setParameter("u", nombreUsuario)
                .getResultStream()
                .findFirst();
    }

    public Optional<CuentaInterna> buscarPorId(Long id) {
        return Optional.ofNullable(em.find(CuentaInterna.class, id));
    }

    public List<CuentaInterna> listar() {
        return em.createQuery("select c from CuentaInterna c order by c.nombreUsuario", CuentaInterna.class)
                .getResultList();
    }

    public long contarAdministradoresActivos() {
        return em.createQuery("select count(c) from CuentaInterna c where c.rol = :rol and c.activo = true", Long.class)
                .setParameter("rol", Rol.ADMINISTRADOR)
                .getSingleResult();
    }

    public long contar() {
        return em.createQuery("select count(c) from CuentaInterna c", Long.class).getSingleResult();
    }

    public CuentaInterna guardar(CuentaInterna cuenta) {
        em.persist(cuenta);
        return cuenta;
    }

    /**
     * Alta de la primera cuenta, segura con varias replicas arrancando a la vez: el bloqueo de PostgreSQL
     * dura hasta el fin de la transaccion, asi que la segunda replica espera y despues ve la cuenta creada.
     *
     * @return false si ya habia cuentas (por ejemplo, las creo otra replica)
     */
    public boolean guardarSiNoHayCuentas(CuentaInterna cuenta) {
        em.createNativeQuery(SQL_BLOQUEO_ALTA_INICIAL)
                .setParameter(1, ESPACIO_ALTA_INICIAL)
                .setParameter(2, 0).getSingleResult();
        if (contar() > 0) {
            return false;
        }
        em.persist(cuenta);
        return true;
    }
}
