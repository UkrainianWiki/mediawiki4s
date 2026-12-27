import * as codex from '@wikimedia/codex'
import { describe, expect, test } from 'vitest'

import { codexUsed } from './needs.ts'

const used = (template: string) =>
  codexUsed([`<script setup lang="ts"></script><template>${template}</template>`], codex)

describe('what the templates ask of Codex', () => {
  test('are read of every form, and an attribute that is none is left out', () => {
    expect(
      used(
        '<div><CdxButton weight="quiet" :disabled="a" aria-label="b" @click="c" />' +
          '<CdxSelect v-if="d" v-model:selected="e" :menu-items="f" /></div>'
      )
    ).toEqual({
      CdxButton: ['@click', 'weight'],
      CdxSelect: ['@update:selected', 'menuItems', 'selected']
    })
  })

  test('are those of a plain v-model and of an object too', () => {
    expect(used('<CdxTextArea v-model="a" v-bind="b ? { autosize: true } : {}" />')).toEqual({
      CdxTextArea: ['@update:modelValue', 'autosize', 'modelValue']
    })
  })

  test('are the events that it sends, and not those of its element', () => {
    expect(
      used('<CdxTextInput @update:model-value="a" @focusin="b" @keydown.enter="c" />')
    ).toEqual({ CdxTextInput: ['@keydown', '@update:modelValue'] })
  })

  test('are joined over the files, and a component without any is there', () => {
    const file = (tag: string) => `<template><p>${tag}</p></template>`
    expect(
      codexUsed([file('<CdxIcon :icon="a" />'), file('<CdxIcon size="small" /><CdxMessage />')], codex)
    ).toEqual({ CdxIcon: ['icon', 'size'], CdxMessage: [] })
  })

  test('that this Codex does not have, a misspelt component, fails the build', () => {
    expect(() => used('<CdxButon />')).toThrow('CdxButon')
  })
})
