export type StudioStandard = 'c++14' | 'c++17' | 'c++20'
export type StudioAction = 'next' | 'step' | 'finish' | 'continue' | 'pause' | 'stop' | 'breakpoints' | 'watches'

export interface StudioLocation {
  file: string | null
  line: number | null
}

export interface StudioDiagnostic extends StudioLocation {
  message: string
}

export interface StudioVariable {
  name: string
  value: string | null
}

export interface StudioVariableChange {
  name: string
  before: string | null
  after: string | null
}

export interface StudioWatchValue {
  expression: string
  value: string | null
  error?: string | null
}

export interface StudioStackFrame {
  function: string | null
  file: string | null
  line: number | null
}

export interface StudioSnapshot {
  location?: StudioLocation | null
  variables?: StudioVariable[]
  watches?: StudioWatchValue[]
  stack?: StudioStackFrame[]
  stdout?: string
  stderr?: string
  exited?: boolean
}

export interface StudioEvent {
  sequence: number
  type?: string
  snapshot?: StudioSnapshot | null
  message?: string | null
  variableChanges?: StudioVariableChange[]
}

export interface StudioEventBatch {
  status: string
  lastSequence: number
  events: StudioEvent[]
}

export interface StudioSession {
  id: string
  status: string
  lastSequence: number
  diagnostics?: StudioDiagnostic[]
}

export interface StudioProject {
  source: string
  standard: StudioStandard
  stdin: string
  breakpoints: { file: string; line: number }[]
  watches?: string[]
}
