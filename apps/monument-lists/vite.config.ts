import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [vue()],
  test: {
    environment: 'jsdom',
    include: ['{editor,gadget,config,tools,dev}/**/*.test.ts'],
    restoreMocks: true,
    unstubGlobals: true
  }
})
