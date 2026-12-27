// What the tools use of Node, declared here so that its types need no package.
declare module 'node:fs' {
  export function createReadStream(path: string, encoding: 'utf8'): AsyncIterable<string>
  export function readdirSync(path: string): string[]
  export function readFileSync(path: string, encoding: 'utf8'): string
  export function existsSync(path: string): boolean
  export function writeFileSync(path: string, text: string): void
  export function appendFileSync(path: string, text: string): void
  export function renameSync(from: string, to: string): void
}

declare module 'node:crypto' {
  export function createHash(algorithm: 'sha256'): {
    update(text: string): { digest(encoding: 'hex'): string }
  }
}

declare const process: {
  argv: string[]
  env: Record<string, string | undefined>
  exitCode?: number
}

interface ImportMeta {
  /** Whether the module is the one that was run. */
  main?: boolean
}
