import { useEffect, useState } from 'react';

/** Returns `value` after it has been stable for `delay` ms. Use for search inputs (no request per keystroke). */
export default function useDebouncedValue(value, delay = 300) {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const id = setTimeout(() => setDebounced(value), delay);
    return () => clearTimeout(id);
  }, [value, delay]);
  return debounced;
}
