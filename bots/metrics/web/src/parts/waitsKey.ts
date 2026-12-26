import type { InjectionKey, Ref } from 'vue'

/** Whether the report shown is of a count that runs and has activities still to be counted. */
export const waitsKey: InjectionKey<Readonly<Ref<boolean>>> = Symbol('waits')
