export type Standard = 'c++14' | 'c++17' | 'c++20'
export type Action = 'next' | 'step' | 'finish' | 'continue' | 'pause' | 'stop'
export interface Project {
  source: string
  standard: Standard
  stdin: string
  breakpoints: { file: string; line: number }[]
}
interface Location {
  file: string | null
  line: number | null
}
interface Diagnostic extends Location {
  message: string
}
export interface Session {
  id: string
  status: string
  lastSequence: number
  diagnostics?: Diagnostic[]
}
export interface EventBatch {
  status: string
  lastSequence: number
  events: { sequence: number }[]
}
export interface Transport {
  createDebug(project: Project): Promise<Session>
  getSession(id: string): Promise<Session>
  debug(id: string, action: Action, expectedSequence: number): Promise<Session>
  subscribe(id: string, onBatch: (batch: EventBatch) => void, options: {
    onDisconnect(): void
  }): () => void
}
export function mountDebugger(root: HTMLElement, options: {
  studio: Transport
  readProject(): Project
  onLocation(location: Location | null, project?: Project): void
  onDiagnostics(diagnostics: Diagnostic[]): void
}): () => void
