// What the tools use of Node, declared here so that its types need no package.
declare module 'node:fs' {
  export function createReadStream(path: string, encoding: 'utf8'): AsyncIterable<string>
  export function readdirSync(path: string): string[]
  export function readFileSync(path: string, encoding: 'utf8'): string
}

declare const process: { argv: string[]; exitCode?: number }

interface ImportMeta {
  /** Whether the module is the one that was run. */
  main?: boolean
}
