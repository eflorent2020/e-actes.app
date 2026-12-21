-- Baseline: the `eactes` schema starts empty. Unqualified names land in it (Flyway default-schema and the
-- JDBC currentSchema are both `eactes`). Add V2__<what>.sql, V3__... next to this file; never edit an applied
-- migration (Flyway checks their checksums at startup). Never reference objects outside `eactes`: the rest of
-- the database belongs to mcp.e-actes.app.
SELECT 1;
