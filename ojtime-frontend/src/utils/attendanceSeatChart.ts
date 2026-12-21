import type { AttendanceSeatLayout, AttendanceStudent } from '@/api/attendance'

/** Rows are front to back. Columns follow the teacher’s view from the podium. */
export function seatNumbers(layout: AttendanceSeatLayout) {
  const { rows, columns, corner, axis, serpentine } = layout
  if (!Number.isInteger(rows) || !Number.isInteger(columns) || rows < 1 || columns < 1
    || rows > 30 || columns > 24 || rows * columns > 300) return []
  return Array.from({ length: rows }, (_, row) =>
    Array.from({ length: columns }, (_, column) => {
      const r = corner.startsWith('BACK') ? rows - 1 - row : row
      const c = corner.endsWith('RIGHT') ? columns - 1 - column : column
      const [major, minor, size] = axis === 'ROW' ? [r, c, columns] : [c, r, rows]
      return 1 + major * size + (serpentine && major % 2 === 1 ? size - 1 - minor : minor)
    }),
  )
}

export function seatOccupancy(students: AttendanceStudent[], capacity: number) {
  const seats = new Map<number, AttendanceStudent[]>()
  const needsSeat: AttendanceStudent[] = []
  const outside: AttendanceStudent[] = []
  const other: AttendanceStudent[] = []
  for (const student of students) {
    if (student.status !== 'PRESENT' && student.status !== 'VERIFY') {
      other.push(student)
      continue
    }
    const text = student.seat?.normalize('NFKC').trim() ?? ''
    if (!text) { needsSeat.push(student); continue }
    const number = /^[0-9]+$/.test(text) ? Number(text) : NaN
    if (!(number >= 1 && number <= capacity)) { outside.push(student); continue }
    const occupants = seats.get(number) ?? []
    occupants.push(student)
    seats.set(number, occupants)
  }
  const conflicts = [...seats.values()].filter(occupants => occupants.length > 1).length
  return { seats, needsSeat, outside, other, conflicts }
}
