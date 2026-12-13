package com.quemsi.model.flow.db.stats;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.bson.Document;

import com.mongodb.client.MongoDatabase;
import com.quemsi.model.util.CommonHelpers;

/**
 * One catalog query (or a short Mongo command budget) for estimated rows and bytes.
 * These figures come from optimizer statistics, not from scanning table data.
 */
public final class CatalogTableStats {
    public static final int QUERY_TIMEOUT_SECONDS = 3;

    private CatalogTableStats() {
    }

    public static List<TableStat> postgres(Connection conn, Set<String> schemas) throws SQLException {
        List<String> names = schemaList(schemas);
        if (names.isEmpty()) {
            return List.of();
        }
        String sql = """
                SELECT n.nspname, c.relname,
                       CASE WHEN c.reltuples < 0 THEN NULL ELSE c.reltuples::bigint END AS estimated_rows,
                       pg_catalog.pg_relation_size(c.oid) AS estimated_bytes
                FROM pg_catalog.pg_class c
                INNER JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
                WHERE c.relkind = 'r' AND n.nspname IN (%s)
                """.formatted(placeholders(names.size()));
        return query(conn, sql, names, "estimated_rows", "estimated_bytes");
    }

    public static List<TableStat> mysql(Connection conn, Set<String> schemas) throws SQLException {
        List<String> names = schemaList(schemas);
        if (names.isEmpty()) {
            return List.of();
        }
        String sql = """
                SELECT TABLE_SCHEMA, TABLE_NAME, TABLE_ROWS, DATA_LENGTH
                FROM information_schema.TABLES
                WHERE TABLE_TYPE = 'BASE TABLE' AND TABLE_SCHEMA IN (%s)
                """.formatted(placeholders(names.size()));
        return query(conn, sql, names, "TABLE_ROWS", "DATA_LENGTH");
    }

    public static List<TableStat> sqlserver(Connection conn, Set<String> schemas) throws SQLException {
        List<String> names = schemaList(schemas);
        if (names.isEmpty()) {
            return List.of();
        }
        String sql = """
                SELECT sch.name AS schema_name, t.name AS table_name,
                       SUM(p.rows) AS estimated_rows,
                       SUM(a.used_pages) * 8192 AS estimated_bytes
                FROM sys.tables t
                INNER JOIN sys.schemas sch ON sch.schema_id = t.schema_id
                INNER JOIN sys.indexes i ON i.object_id = t.object_id AND i.index_id IN (0, 1)
                INNER JOIN sys.partitions p ON p.object_id = t.object_id AND p.index_id = i.index_id
                INNER JOIN sys.allocation_units a ON a.container_id = p.partition_id
                WHERE sch.name IN (%s)
                GROUP BY sch.name, t.name
                """.formatted(placeholders(names.size()));
        return query(conn, sql, names, "estimated_rows", "estimated_bytes");
    }

    public static List<TableStat> oracle(Connection conn, Set<String> schemas) throws SQLException {
        List<String> names = schemaList(schemas);
        if (names.isEmpty()) {
            return List.of();
        }
        String sql = """
                SELECT owner, table_name, num_rows, avg_row_len
                FROM all_tables
                WHERE nested = 'NO' AND owner IN (%s)
                """.formatted(placeholders(names.size()));
        List<TableStat> stats = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, names);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Long rows = nullableLong(rs, "num_rows");
                    Long avg = nullableLong(rs, "avg_row_len");
                    Long bytes = rows != null && avg != null && rows > 0 && avg > 0 ? rows * avg : null;
                    stats.add(TableStat.builder()
                            .table(CommonHelpers.qualifiedName(rs.getString(1), rs.getString(2)))
                            .estimatedRows(rows)
                            .estimatedBytes(bytes)
                            .source("catalog")
                            .build());
                }
            }
        }
        return stats;
    }

    /**
     * Metadata commands only. Stops when the time budget is spent so a large database
     * cannot pin the caller.
     */
    public static List<TableStat> mongo(MongoDatabase database) {
        List<TableStat> stats = new ArrayList<>();
        if (database == null) {
            return stats;
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(QUERY_TIMEOUT_SECONDS);
        String dbName = database.getName();
        for (String collection : database.listCollectionNames()) {
            if (System.nanoTime() > deadline) {
                break;
            }
            if (collection == null || collection.isBlank() || collection.startsWith("system.")) {
                continue;
            }
            try {
                Document collStats = database.runCommand(new Document("collStats", collection).append("scale", 1));
                stats.add(TableStat.builder()
                        .table(CommonHelpers.qualifiedName(dbName, collection))
                        .estimatedRows(number(collStats.get("count")))
                        .estimatedBytes(number(collStats.get("size")))
                        .source("catalog")
                        .build());
            } catch (RuntimeException ignored) {
                /* one collection must not fail the rest */
            }
        }
        return stats;
    }

    private static List<TableStat> query(Connection conn, String sql, List<String> schemas,
            String rowsColumn, String bytesColumn) throws SQLException {
        List<TableStat> stats = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, schemas);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    stats.add(TableStat.builder()
                            .table(CommonHelpers.qualifiedName(rs.getString(1), rs.getString(2)))
                            .estimatedRows(nullableLong(rs, rowsColumn))
                            .estimatedBytes(nullableLong(rs, bytesColumn))
                            .source("catalog")
                            .build());
                }
            }
        }
        return stats;
    }

    private static void bind(PreparedStatement ps, List<String> schemas) throws SQLException {
        for (int i = 0; i < schemas.size(); i++) {
            ps.setString(i + 1, schemas.get(i));
        }
        ps.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
    }

    private static List<String> schemaList(Set<String> schemas) {
        List<String> names = new ArrayList<>();
        if (schemas == null) {
            return names;
        }
        for (String schema : schemas) {
            if (schema != null && !schema.isBlank()) {
                names.add(schema.trim());
            }
        }
        return names;
    }

    private static String placeholders(int count) {
        return String.join(", ", java.util.Collections.nCopies(count, "?"));
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        if (rs.wasNull() || value < 0) {
            return null;
        }
        return value;
    }

    private static Long number(Object value) {
        if (!(value instanceof Number number)) {
            return null;
        }
        if (number.doubleValue() < 0) {
            return null;
        }
        return number.longValue();
    }
}
