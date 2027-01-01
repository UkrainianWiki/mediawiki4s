// What the tools and the build use of Node, declared here so that its types need no package.
declare module 'node:fs' {
  export function createReadStream(path: string, encoding: 'utf8'): AsyncIterable<string>
  export function readdirSync(path: string): string[]
  export function readFileSync(path: string | URL, encoding: 'utf8'): string
  export function existsSync(path: string): boolean
  export function writeFileSync(path: string, text: string): void
  export function appendFileSync(path: string, text: string): void
  export function renameSync(from: string, to: string): void
  export function globSync(pattern: string): string[]
  export function mkdtempSync(prefix: string): string
  export function rmSync(path: string, options: { recursive: boolean }): void
}

declare module 'node:child_process' {
  export function execFileSync(
    file: string,
    args: string[],
    options: { env: Record<string, string | undefined>; stdio: string[] }
  ): void
}

declare module 'node:os' {
  export function tmpdir(): string
}

declare module 'node:path' {
  export function join(...parts: string[]): string
}

declare module 'node:crypto' {
  export function createHash(algorithm: 'sha256'): {
    update(text: string): { digest(encoding: 'hex'): string }
  }
}

declare const process: {
  execPath: string
  argv: string[]
  env: Record<string, string | undefined>
  exitCode?: number
}

interface ImportMeta {
  /** Whether the module is the one that was run. */
  main?: boolean
}
