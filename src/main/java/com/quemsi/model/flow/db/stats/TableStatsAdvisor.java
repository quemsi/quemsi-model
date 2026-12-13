package com.quemsi.model.flow.db.stats;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.quemsi.commons.util.CommonOps;
import com.quemsi.model.flow.db.sql.DbColumn;
import com.quemsi.model.flow.db.sql.DbModel;
import com.quemsi.model.flow.db.sql.DbModel.ReferenceInfo;
import com.quemsi.model.flow.db.sql.DbTable;

/**
 * Turns catalog estimates and backup byte counts into batch-size and subset guidance.
 * Arithmetic only: no database calls.
 */
public final class TableStatsAdvisor {
    public static final int TARGET_PAGE_BYTES = 8 * 1024 * 1024;
    public static final int MIN_BATCH = 100;
    public static final int MAX_BATCH = 50_000;
    /** Catalog estimates below this row count are not an average. */
    public static final long MIN_TRUST_ROWS = 100L;
    public static final int FALLBACK_PAGE_ROWS = 1_000;
    public static final int SUMMARY_TOP = 20;
    public static final long LARGE_ROWS = 100_000L;
    public static final long LARGE_BYTES = 100L * 1024 * 1024;

    private TableStatsAdvisor() {
    }

    public static Integer suggestBatchSize(Long avgRowBytes) {
        if (avgRowBytes == null || avgRowBytes <= 0) {
            return null;
        }
        long raw = TARGET_PAGE_BYTES / avgRowBytes;
        if (raw < MIN_BATCH) {
            return MIN_BATCH;
        }
        if (raw > MAX_BATCH) {
            return MAX_BATCH;
        }
        return (int) raw;
    }

    /**
     * Average row width. Measured backup bytes are trusted at any positive row count.
     * Catalog estimates need at least {@link #MIN_TRUST_ROWS}.
     */
    public static Integer trustworthyAvg(Long bytes, Long rows, boolean measured) {
        if (!measured && (rows == null || rows < MIN_TRUST_ROWS)) {
            return null;
        }
        return avgRowBytes(bytes, rows);
    }

    /**
     * Rows per page. A missing average uses the flow batch, or {@link #FALLBACK_PAGE_ROWS}.
     * A known average is clamped to {@link #MIN_BATCH}–{@link #MAX_BATCH} around {@link #TARGET_PAGE_BYTES}.
     */
    public static int pageRows(Integer avgRowBytes, Integer fallbackBatch) {
        int fallback = fallbackBatch != null && fallbackBatch > 0 ? fallbackBatch : FALLBACK_PAGE_ROWS;
        if (avgRowBytes == null || avgRowBytes <= 0) {
            return fallback;
        }
        Integer suggested = suggestBatchSize(avgRowBytes.longValue());
        return suggested != null ? suggested : fallback;
    }

    /** Page size for one table from catalog estimates only. Written bytes are not known yet. */
    public static int pageRowsForTable(Map<String, TableStat> catalogByName, String qualified, Integer fallbackBatch) {
        if (catalogByName == null || qualified == null) {
            return pageRows(null, fallbackBatch);
        }
        TableStat catalog = lookup(catalogByName, qualified);
        Long rows = catalog != null ? catalog.getEstimatedRows() : null;
        Long bytes = catalog != null ? catalog.getEstimatedBytes() : null;
        return pageRows(trustworthyAvg(bytes, rows, false), fallbackBatch);
    }

    public static Map<String, TableStat> catalogIndex(List<TableStat> catalog) {
        return index(catalog);
    }

    public static TableStatsSnapshot assemble(DbModel model, List<TableStat> catalog, List<TableWriteStat> written,
            Integer batchSize, Integer parallelism, String warning) {
        Map<String, TableStat> catalogByName = index(catalog);
        Map<String, TableWriteStat> writtenByName = new HashMap<>();
        if (written != null) {
            for (TableWriteStat row : written) {
                if (row != null && row.getTable() != null) {
                    writtenByName.put(row.getTable(), row);
                    writtenByName.putIfAbsent(row.getTable().toLowerCase(Locale.ROOT), row);
                }
            }
        }
        Map<String, Integer> inbound = inboundCounts(model);
        List<TableStat> tables = new ArrayList<>();
        if (model != null && model.getTables() != null) {
            List<DbTable> source = new ArrayList<>(model.getTables().values());
            source.sort(Comparator.comparing(DbTable::qualifiedName, String.CASE_INSENSITIVE_ORDER));
            for (DbTable table : source) {
                if (table == null || table.getName() == null) {
                    continue;
                }
                tables.add(enrich(table, model, catalogByName, writtenByName, inbound));
            }
        }
        return finish(tables, batchSize, parallelism, warning);
    }

    public static TableStatsSnapshot forVersion(TableStatsSnapshot full) {
        if (full == null) {
            return null;
        }
        List<TableStat> all = full.getTables() != null ? full.getTables() : List.of();
        List<TableStat> top = all.stream()
                .sorted(Comparator.comparingLong(TableStatsAdvisor::sizeOf).reversed().thenComparing((TableStat ts) -> CommonOps.orDefault(ts.getTable(), "")))
                .limit(SUMMARY_TOP)
                .toList();
        return full.toBuilder()
                .tables(new ArrayList<>(top))
                .tableCount(all.size())
                .truncated(all.size() > SUMMARY_TOP)
                .build();
    }

    static TableStat enrich(DbTable table, DbModel model, Map<String, TableStat> catalogByName,
            Map<String, TableWriteStat> writtenByName, Map<String, Integer> inbound) {
        String qualified = table.qualifiedName();
        TableStat catalog = lookup(catalogByName, qualified);
        TableWriteStat wrote = lookupWrite(writtenByName, qualified);
        Long estimatedRows = catalog != null ? catalog.getEstimatedRows() : null;
        Long estimatedBytes = catalog != null ? catalog.getEstimatedBytes() : null;
        Long exactRows = wrote != null ? wrote.getExactRows() : null;
        Long writtenBytes = wrote != null ? wrote.getWrittenBytes() : null;
        Integer avg = wrote != null
                ? trustworthyAvg(writtenBytes, exactRows, true)
                : trustworthyAvg(estimatedBytes, estimatedRows, false);
        boolean hasPk = table.getPkColumnNames() != null && !table.getPkColumnNames().isEmpty();
        int columns = table.getColumns() != null ? table.getColumns().size() : 0;
        boolean wide = isWide(table);
        int outbound = table.getReferences() != null ? table.getReferences().size() : 0;
        int inboundCount = inbound.getOrDefault(qualified, 0);
        Integer suggested = suggestBatchSize(avg == null ? null : avg.longValue());
        String source = wrote != null ? "archive" : (catalog != null ? "catalog" : "schema");
        return TableStat.builder()
                .table(qualified)
                .estimatedRows(estimatedRows)
                .estimatedBytes(estimatedBytes)
                .exactRows(exactRows)
                .writtenBytes(writtenBytes)
                .avgRowBytes(avg)
                .suggestedBatchSize(suggested)
                .hasPrimaryKey(hasPk)
                .wide(wide)
                .columnCount(columns)
                .outboundFks(outbound)
                .inboundFks(inboundCount)
                .source(source)
                .hint(hint(hasPk, wide, inboundCount, estimatedRows, exactRows, estimatedBytes, writtenBytes))
                .build();
    }

    private static TableStatsSnapshot finish(List<TableStat> tables, Integer batchSize, Integer parallelism,
            String warning) {
        long estimatedBytes = 0;
        long exactRows = 0;
        long writtenBytes = 0;
        boolean anyEstimateBytes = false;
        boolean anyExact = false;
        boolean anyWritten = false;
        for (TableStat stat : tables) {
            if (stat.getEstimatedBytes() != null) {
                estimatedBytes += stat.getEstimatedBytes();
                anyEstimateBytes = true;
            }
            if (stat.getExactRows() != null) {
                exactRows += stat.getExactRows();
                anyExact = true;
            }
            if (stat.getWrittenBytes() != null) {
                writtenBytes += stat.getWrittenBytes();
                anyWritten = true;
            }
        }
        return TableStatsSnapshot.builder()
                .batchSize(batchSize)
                .parallelism(parallelism)
                .tableCount(tables.size())
                .totalEstimatedBytes(anyEstimateBytes ? estimatedBytes : null)
                .totalExactRows(anyExact ? exactRows : null)
                .totalWrittenBytes(anyWritten ? writtenBytes : null)
                .estimatesOnly(!anyExact)
                .truncated(false)
                .warning(warning)
                .tables(tables)
                .build();
    }

    static String hint(boolean hasPk, boolean wide, int inbound, Long estimatedRows, Long exactRows,
            Long estimatedBytes, Long writtenBytes) {
        List<String> parts = new ArrayList<>();
        if (!hasPk) {
            parts.add("No primary key, so it cannot be a subset driver.");
        }
        long rows = exactRows != null ? exactRows : (estimatedRows != null ? estimatedRows : 0);
        long bytes = writtenBytes != null && writtenBytes > 0
                ? writtenBytes
                : (estimatedBytes != null ? estimatedBytes : 0);
        boolean large = rows >= LARGE_ROWS || bytes >= LARGE_BYTES;
        if (large && inbound == 0) {
            parts.add("Large leaf table. Leave it out of subset drivers, or filter it tightly.");
        } else if (large && inbound > 0) {
            parts.add("Large parent. A subset still includes the rows its children reference.");
        }
        if (wide) {
            parts.add("Wide rows. A smaller batch keeps each page modest.");
        }
        return parts.isEmpty() ? null : String.join(" ", parts);
    }

    private static boolean isWide(DbTable table) {
        if (table.getColumns() == null) {
            return false;
        }
        for (DbColumn column : table.getColumns().values()) {
            if (column == null) {
                continue;
            }
            if (!column.isOrderable()) {
                return true;
            }
            String type = ((column.getDataType() != null ? column.getDataType() : "") + " "
                    + (column.getColumnType() != null ? column.getColumnType() : "")).toUpperCase(Locale.ROOT);
            if (type.contains("JSON") || type.contains("BYTEA") || type.contains("VARBINARY")
                    || type.contains("BFILE")) {
                return true;
            }
            Integer max = column.getMaxLength();
            if (max != null && max < 0) {
                return true;
            }
            if (max != null && max >= 8000 && (type.contains("CHAR") || type.contains("TEXT"))) {
                return true;
            }
        }
        return false;
    }

    private static Integer avgRowBytes(Long bytes, Long rows) {
        if (bytes == null || rows == null || bytes <= 0 || rows <= 0) {
            return null;
        }
        long avg = bytes / rows;
        if (avg <= 0) {
            return 1;
        }
        if (avg > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) avg;
    }

    private static Map<String, Integer> inboundCounts(DbModel model) {
        Map<String, Integer> inbound = new HashMap<>();
        if (model == null || model.getReferenceInfos() == null) {
            return inbound;
        }
        for (ReferenceInfo ref : model.getReferenceInfos()) {
            if (ref == null) {
                continue;
            }
            inbound.merge(ref.refQualifiedName(), 1, Integer::sum);
        }
        return inbound;
    }

    private static Map<String, TableStat> index(List<TableStat> catalog) {
        Map<String, TableStat> byName = new HashMap<>();
        if (catalog == null) {
            return byName;
        }
        for (TableStat stat : catalog) {
            if (stat == null || stat.getTable() == null) {
                continue;
            }
            byName.put(stat.getTable(), stat);
            byName.putIfAbsent(stat.getTable().toLowerCase(Locale.ROOT), stat);
        }
        return byName;
    }

    private static TableStat lookup(Map<String, TableStat> byName, String qualified) {
        TableStat stat = byName.get(qualified);
        if (stat != null) {
            return stat;
        }
        return byName.get(qualified.toLowerCase(Locale.ROOT));
    }

    private static TableWriteStat lookupWrite(Map<String, TableWriteStat> byName, String qualified) {
        TableWriteStat stat = byName.get(qualified);
        if (stat != null) {
            return stat;
        }
        return byName.get(qualified.toLowerCase(Locale.ROOT));
    }

    static long sizeOf(TableStat stat) {
        if (stat == null) {
            return 0;
        }
        if (stat.getWrittenBytes() != null && stat.getWrittenBytes() > 0) {
            return stat.getWrittenBytes();
        }
        if (stat.getEstimatedBytes() != null && stat.getEstimatedBytes() > 0) {
            return stat.getEstimatedBytes();
        }
        if (stat.getExactRows() != null) {
            return stat.getExactRows();
        }
        if (stat.getEstimatedRows() != null) {
            return stat.getEstimatedRows();
        }
        return 0;
    }
}
