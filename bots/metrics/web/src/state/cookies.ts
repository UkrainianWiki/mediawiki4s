const aYear = 365 * 24 * 60 * 60

/**
 * Keeps a choice for a year. The bot takes another port at each start, and the browser's storage is
 * kept for each port, while a cookie is shared by all ports of a host.
 */
export function keepInCookie(cookie: string, value: string): void {
  try {
    document.cookie = `${cookie}=${value}; path=/; max-age=${aYear}; SameSite=Strict`
  } catch {
    // A browser that refuses cookies does not know the choice the next time.
  }
}
