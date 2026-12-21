package co.crediya.cartera.infrastructure.adapter.out.persistence;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/** Repositorio de Spring Data de {@link ClientePasarelaEntity}. Ver {@link CreditoJpaRepository}. */
interface ClientePasarelaJpaRepository extends JpaRepository<ClientePasarelaEntity, ClientePasarelaEntity.Clave> {

    /**
     * Inserta la fila solo si el cliente todavía no tiene cuenta en esa pasarela ({@code ON CONFLICT} sobre la clave
     * primaria). Con {@code save} de JPA, una segunda petición simultánea actualizaría la fila de la primera en lugar de
     * fallar. Cualquier otra violación (la cuenta de la pasarela ya es de otro cliente) sí se lanza.
     *
     * @return 1 si insertó la fila, 0 si ya existía
     */
    @Transactional
    @Modifying
    @Query(value = "INSERT INTO clientes_pasarela (cliente_id, pasarela, cliente_pasarela_id, creado_en) "
            + "VALUES (:clienteId, :pasarela, :clientePasarelaId, :creadoEn) "
            + "ON CONFLICT (cliente_id, pasarela) DO NOTHING", nativeQuery = true)
    int insertarSiAusente(@Param("clienteId") String clienteId, @Param("pasarela") String pasarela,
                          @Param("clientePasarelaId") String clientePasarelaId, @Param("creadoEn") Instant creadoEn);
}
