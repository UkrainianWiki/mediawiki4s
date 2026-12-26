<script setup lang="ts">
import type { ReportData, ReportFile } from '../api/types'
import { msg } from '../i18n/messages'
import CopyReport from './CopyReport.vue'
import { fileTexts } from './reportTexts'

/** The files of a saved report, to be downloaded, and the one that is to be copied. */
defineProps<{
  year: number
  files: ReportFile[]
  /** Not there for a report that the page cannot read. */
  report?: ReportData
  reportKey: string
}>()

/** Relative to the page's address, which holds the token. */
function addressOf(year: number, file: ReportFile): string {
  return `api/reports/${year}/files/${file}`
}
</script>

<template>
  <div role="region" :aria-label="msg('heading-files')">
    <copy-report
      v-if="report && files.includes('report.wiki')"
      :key="reportKey"
      :year="year"
      :completeness="report.completeness"
    />
    <ul class="files">
      <li v-for="file in files" :key="file">
        <a class="page__link" :href="addressOf(year, file)" :download="file">{{ file }}</a
        >: {{ msg(fileTexts[file]) }}
      </li>
    </ul>
  </div>
</template>

<style scoped>
.files {
  margin: 0.5rem 0;
  padding-inline-start: 1.25rem;
}
</style>
