# dumps/categories

`dumpsCategories`: `CategoryGraph`, a wiki's categories with their subcategories, articles and Wikidata items, from one run of the [tables](../CLAUDE.md). Known gaps are in [DECISIONS.md](DECISIONS.md).

- **What is in it:** articles are the pages of the main namespace that are not redirects, so a file or a template in a category is left out, and so are hidden categories and those without a page. A redirect in the category namespace is a category still.
- **Three forms of `categorylinks`** are read, told apart by the columns of the run's own `CREATE TABLE`: today's, by `cl_target_id`; the older one, by the title in `cl_to`; and that of the schema's migration, with both. The older two are for runs asked for by their date, so they are no dead code. `CategoryGraph.read` has the details and the memory it takes.
- **Numbers:** categories, articles and links are numbered by page id, the same for the same rows, and hold for their own graph only.
- **The file** of `save` has its layout in `CategoryGraphFile`. Raise its `Version` when the layout or what a graph holds changes: `load` then gives `None` for an old file, and the caller reads the run again. No length in a file is trusted, but its contents have no checksum.
