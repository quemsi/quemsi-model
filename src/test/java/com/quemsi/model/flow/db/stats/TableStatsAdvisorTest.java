package com.quemsi.model.flow.db.stats;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.quemsi.model.flow.db.sql.DbColumn;
import com.quemsi.model.flow.db.sql.DbModel;
import com.quemsi.model.flow.db.sql.DbModel.ReferenceInfo;

public class TableStatsAdvisorTest {

    @Test
    public void suggestBatchSize_clampsToPageBudget() {
        assertThat(TableStatsAdvisor.suggestBatchSize(null), nullValue());
        assertThat(TableStatsAdvisor.suggestBatchSize(100L), equalTo(TableStatsAdvisor.MAX_BATCH));
        assertThat(TableStatsAdvisor.suggestBatchSize(100_000L), equalTo(TableStatsAdvisor.MIN_BATCH));
        int mid = TableStatsAdvisor.suggestBatchSize(1000L);
        assertThat(mid, equalTo(TableStatsAdvisor.TARGET_PAGE_BYTES / 1000));
    }

    @Test
    public void assemble_guidesSubsetAndBatchFromEstimatesAndWrittenBytes() {
        DbModel model = new DbModel();
        model.addTable("audit_log", "public");
        var parent = model.addTable("account", "public");
        parent.getPkColumnNames().add("id");
        var child = model.addTable("invoice", "public");
        child.getPkColumnNames().add("id");
        child.addColumn(DbColumn.builder().name("body").dataType("jsonb").ordinalPosition(1).build());
        ReferenceInfo ref = new ReferenceInfo("invoice_account_fk", "public", "invoice", Set.of("account_id"),
                "public", "account", Set.of("id"));
        model.setReferenceInfos(List.of(ref));
        child.getReferences().add(ref);

        List<TableStat> catalog = List.of(
                TableStat.builder().table("public.audit_log").estimatedRows(2_000_000L).estimatedBytes(500_000_000L).build(),
                TableStat.builder().table("public.account").estimatedRows(50L).estimatedBytes(4_000L).build(),
                TableStat.builder().table("public.invoice").estimatedRows(10L).estimatedBytes(1_000L).build());
        List<TableWriteStat> written = List.of(
                new TableWriteStat("public.invoice", 10, 8_000_000));

        TableStatsSnapshot snap = TableStatsAdvisor.assemble(model, catalog, written, 10_000, 2, null);

        TableStat log = snap.getTables().stream().filter(s -> s.getTable().equals("public.audit_log")).findFirst().orElseThrow();
        assertThat(log.isHasPrimaryKey(), equalTo(false));
        assertThat(log.getHint(), containsString("cannot be a subset driver"));
        assertThat(log.getHint(), containsString("Large leaf"));
        assertThat(log.getSource(), equalTo("catalog"));
        assertThat(log.getAvgRowBytes(), equalTo(250));
        assertThat(log.getSuggestedBatchSize(), equalTo(TableStatsAdvisor.TARGET_PAGE_BYTES / 250));
        assertThat(log.getSuggestedBatchSize(), greaterThan(10_000));

        TableStat account = snap.getTables().stream().filter(s -> s.getTable().equals("public.account")).findFirst().orElseThrow();
        assertThat(account.isHasPrimaryKey(), equalTo(true));
        assertThat(account.getInboundFks(), equalTo(1));
        assertThat(account.getAvgRowBytes(), nullValue());
        assertThat(account.getSuggestedBatchSize(), nullValue());

        TableStat invoice = snap.getTables().stream().filter(s -> s.getTable().equals("public.invoice")).findFirst().orElseThrow();
        assertThat(invoice.isWide(), equalTo(true));
        assertThat(invoice.getExactRows(), equalTo(10L));
        assertThat(invoice.getWrittenBytes(), equalTo(8_000_000L));
        assertThat(invoice.getAvgRowBytes(), equalTo(800_000));
        assertThat(invoice.getSuggestedBatchSize(), equalTo(TableStatsAdvisor.MIN_BATCH));
        assertThat(invoice.getHint(), containsString("Wide rows"));
        assertThat(invoice.getHint(), not(containsString("Current batch")));
        assertThat(invoice.getSource(), equalTo("archive"));
        assertThat(snap.getSuggestedBatchSize(), nullValue());
        assertThat(snap.getTotalExactRows(), equalTo(10L));
        assertThat(snap.isEstimatesOnly(), equalTo(false));
    }

    @Test
    public void forVersion_keepsTheLargestTablesAndTheFullTotals() {
        DbModel model = new DbModel();
        List<TableStat> catalog = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            model.addTable("t" + i, "public");
            catalog.add(TableStat.builder()
                    .table("public.t" + i)
                    .estimatedRows(100L)
                    .estimatedBytes((long) (i + 1) * 1000)
                    .build());
        }
        TableStatsSnapshot full = TableStatsAdvisor.assemble(model, catalog, List.of(), 1000, 1, null);
        TableStatsSnapshot summary = TableStatsAdvisor.forVersion(full);
        assertThat(summary.getTableCount(), equalTo(25));
        assertThat(summary.isTruncated(), equalTo(true));
        assertThat(summary.getTables(), hasSize(TableStatsAdvisor.SUMMARY_TOP));
        assertThat(summary.getTables().get(0).getEstimatedBytes(), equalTo(25_000L));
        assertThat(summary.getTotalEstimatedBytes(), equalTo(full.getTotalEstimatedBytes()));
        assertThat(summary.getTotalEstimatedBytes(), greaterThan(0L));
        assertThat(summary.getSuggestedBatchSize(), nullValue());
    }

    @Test
    public void pageRows_ignoresAOneRowCatalogEstimate() {
        assertThat(TableStatsAdvisor.trustworthyAvg(8192L, 1L, false), nullValue());
        assertThat(TableStatsAdvisor.pageRows(null, 1000), equalTo(1000));
        assertThat(TableStatsAdvisor.pageRows(null, null), equalTo(TableStatsAdvisor.FALLBACK_PAGE_ROWS));
        assertThat(TableStatsAdvisor.pageRows(null, 0), equalTo(TableStatsAdvisor.FALLBACK_PAGE_ROWS));
        var catalog = TableStatsAdvisor.catalogIndex(List.of(
                TableStat.builder().table("public.one_time_tokens").estimatedRows(1L).estimatedBytes(8192L).build()));
        assertThat(TableStatsAdvisor.pageRowsForTable(catalog, "public.one_time_tokens", 1000), equalTo(1000));
    }

    @Test
    public void pageRows_sizesANarrowTableAboveTheFlowBatch() {
        int page = TableStatsAdvisor.pageRows(230, 1000);
        assertThat(page, equalTo(TableStatsAdvisor.TARGET_PAGE_BYTES / 230));
        assertThat(page, greaterThan(1000));
        assertThat(TableStatsAdvisor.pageRows(1, 1000), equalTo(TableStatsAdvisor.MAX_BATCH));
        assertThat(TableStatsAdvisor.trustworthyAvg(8_000_000L, 10L, true), equalTo(800_000));
        assertThat(TableStatsAdvisor.pageRows(800_000, 10_000), equalTo(TableStatsAdvisor.MIN_BATCH));
    }
}
