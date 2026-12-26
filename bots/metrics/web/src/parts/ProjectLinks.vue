<script setup lang="ts">
import { computed } from 'vue'

import { msg } from '../i18n/messages'
import { useProject } from '../state/useProject'
import { linksOf } from './links'

/** The grant request and the published report of the year; nothing when neither has an address. */
const { project, year } = useProject()

const links = computed(() => (project.value ? linksOf(project.value.settings, year.value) : []))
</script>

<template>
  <ul v-if="links.length" class="project-links" :aria-label="msg('links-of', year!)">
    <li v-for="link in links" :key="link.name">
      <a class="page__link" :href="link.address" target="_blank" rel="noopener noreferrer">{{
        link.name
      }}</a>
    </li>
  </ul>
</template>

<style scoped>
.project-links {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 1.5rem;
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}
</style>
