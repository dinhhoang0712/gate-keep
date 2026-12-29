package com.ticketing.shared.application;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

class IdBatchCursorTest {
    @Test
    void revisitsOldRowsEvenWhenNewRowsKeepArrivingDuringASweep() {
        var latest = new AtomicLong(4);
        var cursor = new IdBatchCursor(2);
        IdBatchCursor.BatchReader<Long> reader = (after, through, limit) ->
                LongStream.rangeClosed(after + 1, through).limit(limit).boxed().toList();

        assertThat(cursor.next(latest::get, reader, Long::longValue)).containsExactly(1L, 2L);
        latest.set(7);
        assertThat(cursor.next(latest::get, reader, Long::longValue)).containsExactly(3L, 4L);
        assertThat(cursor.next(latest::get, reader, Long::longValue)).containsExactly(1L, 2L);
    }
}
