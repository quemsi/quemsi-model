package com.quemsi.model.flow.db.stats;

import lombok.Value;

/** Rows and serialized bytes a backup wrote for one table. */
@Value
public class TableWriteStat {
    String table;
    long exactRows;
    long writtenBytes;
}
