// A stale success, error or finally block must not change a newer page.
export function latestRequest() {
  let serial = 0;
  return () => {
    const ticket = ++serial;
    return () => ticket === serial;
  };
}
