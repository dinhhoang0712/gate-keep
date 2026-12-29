package com.ticketing.shared.application;

import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.ToLongFunction;

/** Bounded keyset traversal. A fixed upper bound lets later sweeps revisit rows under continuous writes. */
public final class IdBatchCursor {
    private final int limit;
    private long afterId;
    private long throughId;

    public IdBatchCursor(int limit) {
        this.limit = limit;
    }

    public <T> List<T> next(LongSupplier latestId, BatchReader<T> reader, ToLongFunction<T> rowId) {
        if (afterId == 0) {
            throughId = latestId.getAsLong();
        }
        List<T> batch = reader.read(afterId, throughId, limit);
        afterId = batch.size() == limit && rowId.applyAsLong(batch.getLast()) < throughId
                ? rowId.applyAsLong(batch.getLast()) : 0;
        return batch;
    }

    @FunctionalInterface
    public interface BatchReader<T> {
        List<T> read(long afterId, long throughId, int limit);
    }
}
