package com.quemsi.model.flow.db.stats;

import java.util.ArrayList;
import java.util.List;

import lombok.Value;

/** Outcome of one catalog statistics query. A failure leaves the caller with an empty list. */
@Value
public class CatalogStatsResult {
    List<TableStat> tables;
    String warning;

    public static CatalogStatsResult empty() {
        return new CatalogStatsResult(List.of(), null);
    }

    public static CatalogStatsResult ok(List<TableStat> tables) {
        return new CatalogStatsResult(tables != null ? tables : List.of(), null);
    }

    public static CatalogStatsResult failed(String warning) {
        return new CatalogStatsResult(new ArrayList<>(), warning);
    }
}
