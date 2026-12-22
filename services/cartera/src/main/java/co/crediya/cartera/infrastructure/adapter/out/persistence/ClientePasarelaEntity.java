package co.crediya.cartera.infrastructure.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/**
 * Entidad JPA: la fila de la tabla {@code clientes_pasarela}. Ver {@link CreditoEntity} para la razón de separar las
 * entidades JPA de los tipos de dominio. Aquí no hay tipo de dominio: el dato es solo un identificador.
 *
 * <p>La clave primaria es compuesta (cliente y pasarela). No lleva {@code @Version}: la concurrencia entre dos primeras
 * peticiones la decide la clave primaria de la base de datos.
 */
@Entity
@Table(name = "clientes_pasarela")
class ClientePasarelaEntity {

    @EmbeddedId
    Clave id;

    @Column(name = "cliente_pasarela_id", nullable = false)
    String clientePasarelaId;

    @Column(name = "creado_en", nullable = false)
    Instant creadoEn;

    protected ClientePasarelaEntity() {
        // Constructor requerido por JPA.
    }

    ClientePasarelaEntity(String clienteId, String pasarela, String clientePasarelaId, Instant creadoEn) {
        this.id = new Clave(clienteId, pasarela);
        this.clientePasarelaId = clientePasarelaId;
        this.creadoEn = creadoEn;
    }

    /** Clave primaria compuesta: el cliente de CrediYa y el nombre de la pasarela. */
    @Embeddable
    static class Clave implements Serializable {

        @Column(name = "cliente_id", nullable = false)
        String clienteId;

        @Column(name = "pasarela", nullable = false)
        String pasarela;

        protected Clave() {
            // Constructor requerido por JPA.
        }

        Clave(String clienteId, String pasarela) {
            this.clienteId = clienteId;
            this.pasarela = pasarela;
        }

        @Override
        public boolean equals(Object otro) {
            return otro instanceof Clave c && Objects.equals(clienteId, c.clienteId)
                    && Objects.equals(pasarela, c.pasarela);
        }

        @Override
        public int hashCode() {
            return Objects.hash(clienteId, pasarela);
        }
    }
}
