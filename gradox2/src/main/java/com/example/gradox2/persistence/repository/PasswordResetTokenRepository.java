package com.example.gradox2.persistence.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.gradox2.persistence.entities.PasswordResetToken;
import com.example.gradox2.persistence.entities.User;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {
    Optional<PasswordResetToken> findByToken(String token);

    /**
     * Borrado directo por SQL, sin pasar por el action queue de Hibernate.
     *
     * <p>{@code requestPasswordReset} borra el token viejo e inserta el nuevo en la misma
     * transacción. Con el borrado derivado (cargar entidades + {@code em.remove}) Hibernate encola
     * los DELETE detrás de los INSERT en el flush, así que la segunda petición del mismo usuario
     * chocaba contra el índice único de {@code user_id} (409) aunque la fila vieja iba a borrarse.
     * El borrado en bloque se ejecuta en el acto y deja hueco al insert.
     */
    @Modifying
    @Query("delete from PasswordResetToken t where t.user = :user")
    void deleteByUser(@Param("user") User user);
}
