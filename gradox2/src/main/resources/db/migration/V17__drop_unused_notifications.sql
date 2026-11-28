-- V17: se elimina la tabla `notifications`.
--
-- La entidad `Notification` era código muerto: ningún servicio, repositorio ni controlador la usaba
-- (verificado con grep antes de borrarla), así que la tabla solo existía porque la creó V1 y
-- `ddl-auto=validate` exigía el mapeo. Con la entidad borrada, el esquema deja de arrastrar una
-- tabla en la que nunca se escribió nada. Las notificaciones, cuando se implementen de verdad,
-- tendrán su propia migración con el diseño real.
--
-- El FK `notifications.recipient_id -> users` desaparece con la tabla; ninguna otra migración
-- la referencia (V2..V16 no la tocan).

drop table if exists notifications;
