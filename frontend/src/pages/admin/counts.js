// Pure helpers for "count by state" tiles/charts (no imports so node --test can run them).
/** Total of a page response; null (never 0) when the field is missing so a broken call cannot look like "no data". */
export const totalOf = (page) => (Number.isFinite(page?.totalElements) ? page.totalElements : Number.isFinite(page?.total) ? page.total : null);

/**
 * keys: state codes; results: Promise.allSettled output for the per-state calls (same order); total: unfiltered total or null.
 * Any failed call => that count is null. If the parts do not add up to the unfiltered total the counts are unreliable => all null.
 */
export function settleCounts(keys, results, total = null) {
  const counts = Object.fromEntries(keys.map((k, i) => [k, results[i]?.status === 'fulfilled' ? totalOf(results[i].value) : null]));
  const values = Object.values(counts);
  const complete = values.every((v) => v !== null);
  const consistent = complete && (total === null || values.reduce((a, b) => a + b, 0) === total);
  return { counts: consistent ? counts : Object.fromEntries(keys.map((k) => [k, complete ? null : counts[k]])), consistent, complete };
}
