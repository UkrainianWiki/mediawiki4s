# The local replicas

## The wiki replicas' views

`docker/replicas/views.sql` holds the views of the local replicas ([Tests that write](../CONTRIBUTING.md#tests-that-write)),
made from Wikimedia's own definitions. Nothing of the library is generated from them. The folder
`snapshots/replicas/` holds:

- `sources.tsv`, kept by hand: the four files below, each with its repository, commit, path and
  licence;
- `maintain-views.yaml`: the views that hide something;
- `tables-catalog.yaml`: which tables are public whole;
- `tables-generated.sql`: MediaWiki's own tables;
- `pageassessments-tables.sql`: those of its extension PageAssessments, which `setup.sh` leaves out of
  Commons' database, since Commons has no such extension.

A maintainer refreshes them by hand, never from a workflow:

1. Copy each file unchanged from GitHub at a newer commit (`sources.tsv` gives the address), and set
   that commit, and the licence if it changed, in `sources.tsv`.
2. `python3 scripts/replica-views.py --self-test`, then
   `python3 scripts/replica-views.py > docker/replicas/views.sql`. The script stops at anything in the
   files that it does not read, so that no condition of a view is left out: teach it the new form, with
   a case in its self-test.
3. Read the diff of `views.sql`: a condition that is gone shows what was hidden.
4. `sbt "replicas/test"`, whose `ReplicaViewsSpec` compares `views.sql` with the recorded files, then
   the container specs of the module.

`views.sql` is never edited by hand. A view that a test needs and the file lacks goes in the script's
`WANTED`, and its made-up rows in `docker/replicas/rows.sql`.
