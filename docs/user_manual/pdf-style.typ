// Each chapter starts on a new page.
#show heading.where(level: 1): it => { pagebreak(weak: true); it }
// Tables read better left-aligned, unjustified and with a bold header.
#show table: set align(left)
#show table.cell: set par(justify: false)
#show table.cell.where(y: 0): strong
