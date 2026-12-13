package com.quemsi.model.flow.db.stats;

import java.io.Serializable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Size and shape of one table. Catalog figures are estimates. Backup figures are what was written.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TableStat implements Serializable {
    private String table;
    /** Catalog estimate. Null when the engine has no statistics. */
    private Long estimatedRows;
    /** Catalog heap or data size in bytes. Null when unknown. */
    private Long estimatedBytes;
    /** Rows written by a backup. Null on a live explore. */
    private Long exactRows;
    /** Serialized page bytes written by a backup. Null on a live explore. */
    private Long writtenBytes;
    /** Bytes per row used to suggest a batch size. */
    private Integer avgRowBytes;
    /** Rows per page that keep a page near {@link TableStatsAdvisor#TARGET_PAGE_BYTES}. */
    private Integer suggestedBatchSize;
    private boolean hasPrimaryKey;
    private boolean wide;
    private int columnCount;
    private int outboundFks;
    private int inboundFks;
    /** {@code catalog}, {@code archive}, or {@code schema}. */
    private String source;
    /** Short guidance for subset drivers and batch size. */
    private String hint;
}
