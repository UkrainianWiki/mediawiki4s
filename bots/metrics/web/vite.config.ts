import vue from '@vitejs/plugin-vue'
import { loadEnv } from 'vite'
import { defineConfig } from 'vitest/config'

import { darkMode } from './bundle/darkMode.ts'
import { licences } from './bundle/licences.ts'

/** Where the bot looks for the page among its resources. */
const outDir = 'dist/ua/org/wikimedia/mediawiki4s/bots/metrics/ui/web'

/** The address a running `metrics ui` printed, its token included, from the environment only. */
function botAddress(mode: string): string {
  const address = loadEnv(mode, false, 'METRICS_UI')['METRICS_UI']
  if (!address) throw new Error('set METRICS_UI to the address that metrics ui printed')
  return address
}

export default defineConfig(({ command, mode, isPreview }) => ({
  // The token stands in the page's address, so everything the page loads is relative to it.
  base: './',
  plugins: [vue(), darkMode(), licences()],
  build: {
    outDir,
    emptyOutDir: true,
    sourcemap: false,
    // The page's policy lets it load files of its own only.
    assetsInlineLimit: 0,
    modulePreload: { polyfill: false }
  },
  server:
    command === 'serve' && mode === 'development' && !isPreview
      ? {
          host: '127.0.0.1',
          proxy: { '/api': { target: botAddress(mode), changeOrigin: true } }
        }
      : // A test reads the bot's README, which is beside this project.
        { fs: { allow: ['..'] } },
  test: {
    environment: 'jsdom',
    // Read by tests; any other style is left empty.
    css: { include: /codex-design-tokens/ },
    include: ['{src,bundle}/**/*.test.ts'],
    restoreMocks: true,
    unstubGlobals: true
  }
}))
