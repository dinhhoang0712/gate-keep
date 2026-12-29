# BATCH-11 query performance evidence (synthetic volume, isolated PostgreSQL 16)

rows: tickets=56000 payments=28000 checkin_records=40000 offline_observations=5000

| service call | median ms (5 runs) |
|---|---|
| EventReportService.report | 274 |
| EventAnalyticsService.analytics(30d, compare) | 215 |
| GetCheckinAnalyticsApplicationService.getAnalytics | 206 |
| writePaymentsCsv (20,000 rows) | 361 |

## EXPLAIN (ANALYZE, BUFFERS)

### finance CTE (report)
```
HashAggregate  (cost=5250.27..5250.28 rows=1 width=102) (actual time=57.001..57.023 rows=1 loops=1)
  Group Key: p.provider, p.provider_environment, p.status
  Batches: 1  Memory Usage: 24kB
  Buffers: shared hit=2172
  ->  Hash Join  (cost=3808.11..4733.63 rows=25832 width=58) (actual time=37.489..50.199 rows=20000 loops=1)
        Hash Cond: (p.reservation_id = rt.reservation_id)
        Buffers: shared hit=2172
        ->  Seq Scan on payment_requests p  (cost=0.00..852.00 rows=28000 width=54) (actual time=0.033..5.271 rows=28000 loops=1)
              Buffers: shared hit=572
        ->  Hash  (cost=3485.21..3485.21 rows=25832 width=36) (actual time=36.423..36.430 rows=20000 loops=1)
              Buckets: 32768  Batches: 1  Memory Usage: 1663kB
              Buffers: shared hit=1600
              ->  Subquery Scan on rt  (cost=2968.57..3485.21 rows=25832 width=36) (actual time=25.742..32.029 rows=20000 loops=1)
                    Buffers: shared hit=1600
                    ->  HashAggregate  (cost=2968.57..3226.89 rows=25832 width=36) (actual time=25.739..30.237 rows=20000 loops=1)
                          Group Key: t.reservation_id
                          Batches: 1  Memory Usage: 3089kB
                          Buffers: shared hit=1600
                          ->  Hash Join  (cost=1.47..2567.12 rows=40145 width=28) (actual time=0.145..16.021 rows=40000 loops=1)
                                Hash Cond: (t.ticket_type_id = tt.ticket_type_id)
                                Buffers: shared hit=1600
                                ->  Seq Scan on tickets t  (cost=0.00..2439.00 rows=40145 width=32) (actual time=0.053..10.714 rows=40000 loops=1)
                                      Filter: ((reservation_id IS NOT NULL) AND (event_id = '59e9f59b-8a19-465a-b680-5c65f60f7891'::uuid) AND ((source)::text = 'PURCHASE'::text))
                                      Rows Removed by Filter: 16000
                                      Buffers: shared hit=1599
                                ->  Hash  (cost=1.21..1.21 rows=21 width=28) (actual time=0.049..0.051 rows=21 loops=1)
                                      Buckets: 1024  Batches: 1  Memory Usage: 10kB
                                      Buffers: shared hit=1
                                      ->  Seq Scan on ticket_types tt  (cost=0.00..1.21 rows=21 width=28) (actual time=0.008..0.013 rows=21 loops=1)
                                            Buffers: shared hit=1
Planning:
  Buffers: shared hit=561
Planning Time: 2.989 ms
Execution Time: 59.314 ms
```

### check-in offline-confirmed accepted (driven from observations)
```
GroupAggregate  (cost=991.69..1012.52 rows=200 width=24) (actual time=6.143..6.144 rows=1 loops=1)
  Group Key: c.device_id
  Buffers: shared hit=291
  ->  Sort  (cost=991.69..997.97 rows=2511 width=24) (actual time=5.749..5.889 rows=5000 loops=1)
        Sort Key: c.device_id, c.id
        Sort Method: quicksort  Memory: 349kB
        Buffers: shared hit=291
        ->  Merge Join  (cost=555.98..849.89 rows=2511 width=24) (actual time=2.934..4.964 rows=5000 loops=1)
              Merge Cond: (c.id = o.checkin_record_id)
              Buffers: shared hit=288
              ->  Index Scan using checkin_records_pkey on checkin_records c  (cost=0.29..1903.29 rows=20085 width=24) (actual time=0.028..0.962 rows=5001 loops=1)
                    Filter: ((event_id = '59e9f59b-8a19-465a-b680-5c65f60f7891'::uuid) AND ((outcome)::text = 'ACCEPTED'::text))
                    Buffers: shared hit=102
              ->  Sort  (cost=555.69..568.19 rows=5000 width=8) (actual time=2.895..3.072 rows=5000 loops=1)
                    Sort Key: o.checkin_record_id
                    Sort Method: quicksort  Memory: 193kB
                    Buffers: shared hit=186
                    ->  Seq Scan on offline_observations o  (cost=0.00..248.50 rows=5000 width=8) (actual time=0.013..2.086 rows=5000 loops=1)
                          Filter: (event_id = '59e9f59b-8a19-465a-b680-5c65f60f7891'::uuid)
                          Buffers: shared hit=186
Planning:
  Buffers: shared hit=341
Planning Time: 3.898 ms
Execution Time: 6.355 ms
```

### REJECTED alternative kept for the record: per-accepted-row EXISTS over observations
```
Aggregate  (cost=4992404.15..4992404.16 rows=1 width=8) (actual time=3395.523..3395.525 rows=1 loops=1)
  Buffers: shared hit=3255827
  ->  Bitmap Heap Scan on checkin_records c  (cost=278.16..1231.44 rows=20085 width=8) (actual time=0.379..7.849 rows=20000 loops=1)
        Recheck Cond: ((event_id = '59e9f59b-8a19-465a-b680-5c65f60f7891'::uuid) AND ((outcome)::text = 'ACCEPTED'::text))
        Heap Blocks: exact=345
        Buffers: shared hit=362
        ->  Bitmap Index Scan on idx_checkin_records_event_outcome  (cost=0.00..273.14 rows=20085 width=0) (actual time=0.343..0.343 rows=20000 loops=1)
              Index Cond: ((event_id = '59e9f59b-8a19-465a-b680-5c65f60f7891'::uuid) AND ((outcome)::text = 'ACCEPTED'::text))
              Buffers: shared hit=17
  SubPlan 1
    ->  Seq Scan on offline_observations o  (cost=0.00..248.50 rows=1 width=0) (actual time=0.159..0.159 rows=0 loops=20000)
          Filter: (checkin_record_id = c.id)
          Rows Removed by Filter: 4375
          Buffers: shared hit=3255465
Planning:
  Buffers: shared hit=305
Planning Time: 3.320 ms
JIT:
  Functions: 10
  Options: Inlining true, Optimization true, Expressions true, Deforming true
  Timing: Generation 0.467 ms, Inlining 60.503 ms, Optimization 71.226 ms, Emission 43.314 ms, Total 175.511 ms
Execution Time: 3416.417 ms
```

### eligible vs attended
```
Aggregate  (cost=336144.31..336144.32 rows=1 width=16) (actual time=41.292..41.294 rows=1 loops=1)
  Buffers: shared hit=101599
  ->  Seq Scan on tickets t  (cost=0.00..2439.00 rows=40145 width=32) (actual time=6.041..12.138 rows=40000 loops=1)
        Filter: ((event_id = '59e9f59b-8a19-465a-b680-5c65f60f7891'::uuid) AND ((status)::text = 'ISSUED'::text))
        Rows Removed by Filter: 16000
        Buffers: shared hit=1599
  SubPlan 1
    ->  Index Scan using idx_checkin_records_accepted_entry on checkin_records c  (cost=0.29..8.31 rows=1 width=0) (actual time=0.001..0.001 rows=0 loops=40000)
          Index Cond: (ticket_id = t.ticket_id)
          Filter: (event_id = t.event_id)
          Buffers: shared hit=100000
Planning:
  Buffers: shared hit=396
Planning Time: 2.146 ms
JIT:
  Functions: 14
  Options: Inlining false, Optimization false, Expressions true, Deforming true
  Timing: Generation 0.554 ms, Inlining 0.000 ms, Optimization 0.390 ms, Emission 5.633 ms, Total 6.577 ms
Execution Time: 55.104 ms
```
