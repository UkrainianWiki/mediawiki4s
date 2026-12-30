# tables

A row described once as typed columns and written in any format: `tables` is the unpublished aggregate of three published modules.

| Module | Package | What it holds |
|---|---|---|
| `core` (`mediawiki4s-tables`), on `model` for namespaces and titles | `tables` | `Cell`, `Column`, `Columns`, `TableFormat`, `RowSink`; `TextTable`, `Tsv`, `WikiTable`, `HtmlTable`; reading by header |
| `csv` (`mediawiki4s-tables-csv`), on FastCSV | `tables.csv` | `Csv`, `Formulas` |
| `json` (`mediawiki4s-tables-json`), on ujson | `tables.json` | `JsonLines`, `JsonArray`, `JsonColumns` |

- **A column has a plain cell, which every format escapes.** Only a markup column (`Column.markup`) has text that is written as given, and only by `WikiTable`. So what came from a wiki or a person never goes into a markup column unescaped.
- **What each format escapes** is in its scaladoc: `WikiTable` whatever could change the table or the page (`WikiTable.Markup`; a link to a category or a file gets a leading `:`), `HtmlTable` everything, `Tsv` a tab and a line break as spaces.
- **`Csv` keeps a spreadsheet's formulas out only when asked** (`neutraliseFormulas`), on text cells and headers.
- Two columns with one header are refused. For no rows a format with a header writes it, `JsonLines` nothing and `JsonArray` `[]`.
- `TextTable` takes its widths from the first `SampleRows` (100) rows, and cuts only when it is given a width.
- `Csv` is not buffered: a row's record is in the writer when `onRow` runs.
- **Reading** (`Field`, `Record`, `Tsv.records`, `Csv.records`) goes by the header. A column named twice or a missing required one is refused before any row, with a `ReadError`.

`mwx` writes through these formats (`Formats`, over `IoLines`, which keeps a line break in a quoted CSV field), and the popular bot's list, sheet and review table are column descriptions over them. `JsonColumns.fromFirst` are `mwx`'s columns of an answer.
