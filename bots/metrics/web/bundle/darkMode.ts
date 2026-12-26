/** The colours of Codex's dark mode, a sheet with one rule, for `:root`. */
const sheet = /\/node_modules\/@wikimedia\/codex-design-tokens\/theme-wikimedia-ui-mode-dark\.css$/

const oneRule = /^\s*:root\s*\{([^{}]*)\}\s*$/

/**
 * Makes the sheet of Codex's dark mode, which holds wherever it is loaded, hold only where the page
 * is to be dark.
 */
export function darkMode() {
  return {
    name: 'dark-mode',
    // Before Vite reads the style.
    enforce: 'pre' as const,
    transform(text: string, id: string): string | undefined {
      return sheet.test(id.replaceAll('\\', '/')) ? inDarkMode(text) : undefined
    }
  }
}

/**
 * The rule of `text` for a root whose attribute `data-theme` is `dark`, and for one without the
 * attribute while the system is dark. It is for the screen alone: what is printed is light.
 */
export function inDarkMode(text: string): string {
  const colours = oneRule.exec(text.replace(/\/\*[\s\S]*?\*\//g, ''))?.[1]
  if (colours === undefined) throw new Error('the sheet of the dark mode is not of one rule for :root')
  const rule = (selector: string) => `${selector} {\n  color-scheme: dark;${colours}}`
  return (
    `@media screen {\n${rule(":root[data-theme='dark']")}\n}\n` +
    `@media screen and (prefers-color-scheme: dark) {\n${rule(':root:not([data-theme])')}\n}\n`
  )
}
