-- V18: se elimina la tabla `delegations`.
--
-- La delegación de voto se pospuso por decisión del producto (spec multi-grado S8: «no quiero
-- delegación de voto de momento»), pero la entidad `Delegation`, sus colecciones en `User` y esta
-- tabla quedaron en el esquema sin que ningún servicio, repositorio ni controlador las usara
-- (verificado con grep antes de borrarlas). Es el mismo caso que `notifications` (V17): esquema
-- muerto que `ddl-auto=validate` obligaba a arrastrar.
--
-- Cuando la delegación se implemente de verdad, tendrá su propio diseño y su propia migración:
-- el esquema previsto hoy (solo delegador/delegatario/fecha, sin votación de origen ni período de
-- validez) no representa la feature real.
--
-- Los FK `delegations.delegator_id/delegatee_id -> users` desaparecen con la tabla; ninguna otra
-- migración la referencia (V2..V17 no la tocan).

drop table if exists delegations;
