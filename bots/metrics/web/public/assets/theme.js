// Runs before the page is painted first, so that one that is to be dark never shows light: puts the
// theme chosen before (the cookie that src/theme.ts writes) at the root, or nothing for the system's.
try {
  const start = 'metrics-theme='
  const kept = document.cookie.split('; ').find((one) => one.startsWith(start))
  const theme = kept?.slice(start.length)
  if (theme === 'light' || theme === 'dark') document.documentElement.dataset.theme = theme
} catch {
  // A browser that refuses cookies shows the page as the system is.
}
