-- V19: columna de búsqueda normalizada para el listado paginado de archivos (GET /files).
--
-- La búsqueda por texto en la base tiene que ser insensible a acentos («algebra» encuentra
-- «Álgebra»), y eso no es portable entre H2 (tests) y PostgreSQL (producción) sin extensiones
-- como unaccent. En vez de normalizar en SQL, cada archivo guarda un `search_text` ya
-- normalizado en Java (minúsculas, sin diacríticos, espacios colapsados) con título, nombre
-- original, asignatura y grado; la consulta compara contra esa columna con un LIKE simple.
--
-- El backfill de las filas existentes lo hace BackfillRunner al arrancar (solo filas con
-- search_text nulo: es idempotente), no la migración: el cálculo vive en un solo lugar (Java)
-- y la migración no duplica la normalización en SQL.

alter table if exists files add column if not exists search_text varchar(2048);
