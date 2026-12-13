package com.quemsi.model.flow.db.stats;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Table statistics for explore, and the summary stored on a backup version.
 * The archive file keeps every table. The version keeps the largest ones.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TableStatsSnapshot implements Serializable {
    private Integer batchSize;
    private Integer parallelism;
    /** Unused. Page size is per table on {@link TableStat#getSuggestedBatchSize()}. */
    private Integer suggestedBatchSize;
    private int tableCount;
    private Long totalEstimatedBytes;
    private Long totalExactRows;
    private Long totalWrittenBytes;
    /** True when no table has a counted or written row total. */
    private boolean estimatesOnly;
    /** True when {@link #tables} is a largest-first subset of {@link #tableCount}. */
    private boolean truncated;
    private String warning;
    @Builder.Default
    private List<TableStat> tables = new ArrayList<>();
}
